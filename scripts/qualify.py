#!/usr/bin/env python3
"""Run one reviewed, local development stage. See qualify.md."""
import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import tempfile
import time


def require(ok, message):
    if not ok:
        raise ValueError(message)


def safe(root, name):
    p = Path(name)
    require(not p.is_absolute() and p.parts and '..' not in p.parts
            and str(p) == name, f'unsafe path {name}')
    result = root / p
    require(result.resolve() == result, f'link in {result}')
    return result


def fingerprint(path):
    require(path.is_file() and not path.is_symlink(), f'invalid file {path}')
    with path.open('rb') as stream:
        return dict(size=os.fstat(stream.fileno()).st_size,
                    sha256=hashlib.file_digest(stream, 'sha256').hexdigest())


def save(path, data):
    tmp = path.with_suffix('.tmp')
    with tmp.open('x') as stream:
        json.dump(data, stream, sort_keys=True)
        stream.flush()
        os.fsync(stream.fileno())
    tmp.replace(path)
    directory_fd = os.open(path.parent, os.O_DIRECTORY)
    try:
        os.fsync(directory_fd)
    finally:
        os.close(directory_fd)


def resources(root):
    fs = os.statvfs(root)
    mem = int(next(line.split()[1] for line in Path('/proc/meminfo')
                   .read_text().splitlines() if line.startswith('MemAvailable:'))) * 1024
    base = Path('/sys/fs/cgroup')
    for line in Path('/proc/self/cgroup').read_text().splitlines():
        if line.startswith('0::'):
            group = base / line[3:].lstrip('/')
            require('..' not in group.parts and group.resolve().is_relative_to(base), 'unknown cgroup')
            while True:
                limit = group / 'memory.max'
                if limit.exists() and (cap := limit.read_text().strip()) != 'max':
                    mem = min(mem, max(0, int(cap) - int((group / 'memory.current').read_text())))
                if group == base:
                    break
                group = group.parent
    return dict(disk=fs.f_bavail * fs.f_frsize, memory=mem)


def source(plan, work):
    def git(*args):
        return subprocess.check_output(['/usr/bin/git', '--no-replace-objects', *args],
                                       env={'PATH': '/usr/bin', 'GIT_CONFIG_NOSYSTEM': '1', 'GIT_NO_LAZY_FETCH': '1'},
                                       timeout=30)
    for ref, field in [('HEAD', 'commit'), ('HEAD^{tree}', 'tree')]:
        require(git('rev-parse', ref).decode().strip() == plan[field], field)

    def materialize():
        files = {}
        for entry in git('ls-tree', '-rz', plan['tree']).split(b'\0')[:-1]:
            meta, name = entry.split(b'\t', 1)
            files[name.decode()] = meta.decode().split()
        for name in plan['paths']:
            dest = safe(work / 'src', name)
            mode, kind, oid = files[name]
            require(mode in ('100644', '100755') and kind == 'blob', name)
            dest.parent.mkdir(parents=True, exist_ok=True)
            with dest.open('xb') as out:
                out.write(git('cat-file', 'blob', oid))
            dest.chmod(int(mode, 8) & 0o777)

    return materialize


def command(work, argv, local):
    require(isinstance(argv, list) and argv and all(isinstance(a, str) for a in argv),
            'expected argv')
    env = dict(PATH='/usr/bin:/bin', HOME=str(work / 'home'), TMPDIR=str(work / 'tmp'),
               LC_ALL='C', TZ='UTC')
    for name in ('home', 'tmp', 'out', 'src', 'inputs'):
        (work / name).mkdir(exist_ok=True)
    if local:
        return argv, env
    env.update(HOME='/work/home', TMPDIR='/work/tmp')
    cmd = ['/usr/bin/bwrap', '--unshare-all', '--die-with-parent', '--cap-drop', 'ALL',
           '--dir', '/work', '--proc', '/proc', '--dev', '/dev']
    for host in ('/usr', '/bin', '/lib', '/lib64'):
        if Path(host).is_symlink():
            cmd += ['--symlink', os.readlink(host), host]
        elif Path(host).is_dir():
            cmd += ['--dir', host, '--ro-bind', host, host]
    for name in ('src', 'inputs', 'home', 'tmp', 'out'):
        target = '/work/' + name
        flag = '--ro-bind' if name in ('src', 'inputs') else '--bind'
        cmd += ['--dir', target, flag, str(work / name), target]
    return cmd + ['--chdir', '/work', '--', *argv], env


def execute(cmd, env, work, log, seconds, result):
    require(type(seconds) is int and 0 < seconds <= 86400, 'timeout')
    stop = []
    signals = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP)
    previous = {s: signal.signal(s, lambda sig, frame: stop.append(sig)) for s in signals}
    try:
        started = time.monotonic()
        child = subprocess.Popen(cmd, cwd=work, env=env, start_new_session=True,
                                 stdout=log, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL)
        try:
            while not os.waitid(os.P_PID, child.pid, os.WEXITED | os.WNOHANG | os.WNOWAIT):
                if stop:
                    raise InterruptedError(f'signal {stop[0]}')
                if time.monotonic() - started >= seconds:
                    raise TimeoutError('stage timed out')
                time.sleep(.04)
        finally:
            # Keep the session leader unreaped until group signalling is complete.
            try:
                os.killpg(child.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            result['exit'] = child.wait(timeout=5)
        require(not stop and result['exit'] == 0, 'command interrupted or failed')
    finally:
        for sig, handler in previous.items():
            signal.signal(sig, handler)


def run(args, root, attempt, log, result):
    if args.evidence is not None:
        from replay import replay
        return replay(args, root, attempt, log, result)
    if args.policy:
        from workflow import workflow
        return workflow(args, root, attempt, log, result)
    require(not args.preview and not args.hello, 'workflow policy required')
    plan = json.loads(args.plan.read_bytes())
    require(not set(plan).intersection({'mounts', 'focused', 'release', 'host', 'metadata'}),
            'workflow policy required')
    require(plan['guard'] is True, 'guard')
    key = hashlib.sha256(json.dumps([plan, args.trusted_local, fingerprint(Path(__file__))],
                                    sort_keys=True).encode()).hexdigest()
    result.update(key=key, plan=plan, local=args.trusted_local)
    work = attempt / 'work'
    work.mkdir()
    available = result['available'] = resources(work)
    for field, value in available.items():
        minimum = plan[field]
        require(type(minimum) is int and 0 <= minimum <= value, field)
    materialize = source(plan, work)
    for name, expected in plan['inputs'].items():
        src = safe(Path.cwd(), name)
        require(fingerprint(src) == expected, name)
    outputs = plan['outputs']
    require(isinstance(outputs, list) and len(set(outputs)) == len(outputs), 'outputs')
    for name in outputs:
        safe(work / 'out', name)
    for old in root.glob('run-*/receipt.json'):
        if old.is_symlink() or old.parent.is_symlink():
            continue
        try:
            prior = json.loads(old.read_bytes())
            if prior['status'] != 'passed' or prior['key'] != key:
                continue
            artifacts = {n: fingerprint(safe(old.parent / 'artifacts', n)) for n in outputs}
            if artifacts == prior['artifacts']:
                result.update(status='reused', origin=str(old), artifacts=artifacts)
                return
        except (OSError, ValueError, KeyError, TypeError):
            continue
    materialize()
    for name, expected in plan['inputs'].items():
        target = work / 'inputs' / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(safe(Path.cwd(), name), target)
        require(fingerprint(target) == expected, name)
    cmd, env = command(work, plan['argv'], args.trusted_local)
    result['stage'] = 'execute'
    execute(cmd, env, work, log, plan['seconds'], result)
    result['stage'] = 'qualify'
    artifacts = result['artifacts'] = {}
    for name in outputs:
        src = safe(work / 'out', name)
        expected = fingerprint(src)
        dest = attempt / 'artifacts' / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy(src, dest)
        artifacts[name] = fingerprint(dest)
        require(artifacts[name] == expected, name)
    result.update(status='passed')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('plan', type=Path)
    parser.add_argument('store', type=Path)
    parser.add_argument('--trusted-local', action='store_true')
    parser.add_argument('--policy', type=Path)
    parser.add_argument('--evidence', type=Path, help='offline native assertions over a pinned origin')
    parser.add_argument('--preview', action='store_true')
    parser.add_argument('--hello', action='store_true', help='local bundled synthetic example only')
    args = parser.parse_args()
    root = args.store.absolute()
    require(root.resolve() == root, 'unsafe store')
    root.mkdir(mode=0o700, exist_ok=True)
    require(root.stat().st_uid == os.getuid() and not root.stat().st_mode & 0o077,
            'store must be private and owned by caller')
    lock = os.open(root, os.O_DIRECTORY | os.O_NOFOLLOW)
    attempt = Path(tempfile.mkdtemp(prefix='run-', dir=root))
    result = dict(status='failed', stage='preflight', directory=str(attempt))
    with (attempt / 'raw.log').open('xb') as log:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            run(args, root, attempt, log, result)
        except (Exception, KeyboardInterrupt) as exc:
            result['error'] = repr(exc)
        finally:
            log.flush()
            os.fsync(log.fileno())
            save(attempt / 'receipt.json', result)
            os.close(lock)
    print(json.dumps(result))
    return int(result['status'] == 'failed')


if __name__ == '__main__':
    raise SystemExit(main())
