"""Development preflight and portable, single-commit Git bundle receipts."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

from qualify import fingerprint, require, safe


def unique(items):
    result = dict(items)
    require(len(result) == len(items), 'duplicate key')
    return result


def read(path):
    return json.loads(path.read_bytes(), object_pairs_hook=unique,
                      parse_constant=lambda x: require(False, 'invalid number'))


def directory(path):
    require(path.is_absolute() and path != Path('/') and path.resolve() == path
            and path.is_dir(), 'expected private absolute directory')
    return path


def member(root, name):
    parts = Path(name).parts
    require(parts and not Path(name).is_absolute() and '..' not in parts, 'unsafe path')
    current = root
    for part in parts:
        current /= part
        require(not current.is_symlink(), 'linked component')
    return safe(root, name)


def fixture_args(work, policy, plan):
    """Build a new, typed fixture tree before binding it read-only."""
    directory(work)
    root = work / 'fixtures'
    root.mkdir(mode=0o700)
    prefix = '/work/fixtures'
    argv = _fixture(root, work / 'inputs', policy, plan, prefix, True)['argv']
    return ['--dir', prefix, *argv]


def fixture(root, inputs, policy, plan):
    return _fixture(root, inputs, policy, plan, '', False)


def _fixture(root, inputs, policy, plan, prefix, prepare):
    directory(root)
    directory(inputs)
    require(not root.is_relative_to(inputs) and not inputs.is_relative_to(root),
            'overlapping roots')
    require(type(policy) is list and policy and policy == plan, 'unapproved mounts')
    args = ['--ro-bind', str(root), prefix or '/']
    binds = []
    seen = set()
    for row in plan:
        require(type(row) is dict and set(row) == {'source', 'target', 'type', 'mode'}
                and all(type(x) is str and x and '\0' not in x for x in row.values())
                and row['mode'] == 'ro' and row['type'] in ('file', 'directory'),
                'invalid bind')
        target = row['target']
        require(target.startswith('/'), 'absolute target required')
        dest = member(root, target[1:])
        source = member(inputs, row['source'])
        require(all(not dest.is_relative_to(p) and not p.is_relative_to(dest)
                    for p in seen), 'shadowed mount')
        seen.add(dest)
        check_node(source, row['type'])
        binds.append((dest, row['type']))
        args.extend(['--ro-bind', str(source), prefix + target])
    for dest, kind in binds:
        if prepare:
            dest.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
            if kind == 'file':
                dest.touch(mode=0o600, exist_ok=False)
            else:
                dest.mkdir(mode=0o700)
        require(dest.is_file() if kind == 'file' else dest.is_dir(),
                f'missing or wrong type {dest}')
    check_node(root, 'directory')
    return dict(argv=args, mounts=plan)


def check_node(path, kind):
    require(path.is_file() if kind == 'file' else path.is_dir(),
            f'missing or wrong type {path}')
    if kind == 'file':
        require(path.stat().st_nlink == 1, 'hard-linked file')
        return
    for current, dirs, files in os.walk(path, onerror=raise_error):
        for name in dirs + files:
            child = Path(current) / name
            require(not child.is_symlink() and (child.is_dir() or
                    (child.is_file() and child.stat().st_nlink == 1)),
                    'unsafe directory entry')


def raise_error(error):
    raise error


def metadata(prior, candidate, allowed):
    for record in (prior, candidate):
        require(type(record) is dict and {'buildtool', 'deps', 'options'} <= record.keys()
                and all(type(k) is str and k for k in record)
                and type(record['buildtool']) is str and record['buildtool']
                and all(type(record[k]) is list and all(type(x) is str for x in record[k])
                        for k in ('deps', 'options')), 'invalid metadata')
    require(prior.keys() == candidate.keys(), 'metadata fields changed')
    delta = {k: [v, candidate[k]] for k, v in prior.items()
             if json.dumps(v, sort_keys=True) != json.dumps(candidate[k], sort_keys=True)}
    require(delta == allowed and set(delta) <= {'buildtool'}, 'unexpected metadata delta')
    return dict(prior=prior, candidate=candidate, delta=delta)


def git(*args, cwd=None):
    return subprocess.check_output(['git', '-c', 'core.hooksPath=/dev/null', *args],
                                   cwd=cwd, timeout=60, env=dict(PATH='/usr/bin:/bin',
                                   GIT_CONFIG_NOSYSTEM='1', GIT_CONFIG_GLOBAL='/dev/null',
                                   GIT_NO_REPLACE_OBJECTS='1', GIT_ALLOW_PROTOCOL=''))


def verify(bundle, base, paths, digest, *, packing=False):
    require(re.fullmatch('[0-9a-f]{40}', base) and
            (packing or git('rev-parse', 'HEAD').decode().strip() == base), 'wrong checkout base')
    require(paths and len(set(paths)) == len(paths), 'expected unique paths')
    bundle = bundle.absolute()
    require(bundle.resolve() == bundle, 'linked bundle')
    stamp = fingerprint(bundle)
    require(stamp['sha256'] == digest, 'bundle digest mismatch')
    with bundle.open('rb') as stream:
        require(stream.readline() == b'# v2 git bundle\n'
                and stream.readline().split()[0] == b'-' + base.encode(),
                'wrong bundle prerequisite')
        head, ref = stream.readline().split()
        require(ref == b'HEAD' and stream.readline() == b'\n'
                and re.fullmatch(b'[0-9a-f]{40}', head), 'unexpected bundle refs')
    tip = head.decode()
    with tempfile.TemporaryDirectory() as temp:
        repo = Path(temp)
        git('init', '--bare', '-q', cwd=repo)
        objects = git('rev-parse', '--path-format=absolute', '--git-path', 'objects').decode().strip()
        require('\n' not in objects, 'invalid object directory')
        (repo / 'objects/info/alternates').write_text(objects + '\n')

        def run(*args):
            return git(*args, cwd=repo)

        run('update-ref', 'refs/heads/base', base)
        run('bundle', 'verify', bundle)
        run('bundle', 'unbundle', bundle)
        require(run('rev-list', '--parents', '-1', tip).decode().split() == [tip, base],
                'expected single direct commit')
        names = run('diff-tree', '--no-commit-id', '-r', '--no-renames',
                    '--name-only', '-z', base, tip).decode().split('\0')[:-1]
        require(sorted(names) == sorted(paths), 'unexpected path delta')
        for name in names:
            safe(repo, name)
            require('.git' not in Path(name).parts, 'reserved path')
            for rev in (base, tip):
                entry = run('--literal-pathspecs', 'ls-tree', '-z', rev, '--', name)
                require(not entry or entry.startswith((b'100644 blob ', b'100755 blob ')),
                        'nonregular change')
    require(fingerprint(bundle) == stamp, 'bundle changed')
    return dict(base=base, tip=tip, paths=names, bundle=stamp)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(required=True, dest='action')
    mounts = commands.add_parser('fixture')
    for key in ('root', 'inputs', 'policy', 'plan'):
        mounts.add_argument(key, type=Path)
    meta = commands.add_parser('metadata')
    for key in ('prior', 'candidate', 'allowed'):
        meta.add_argument(key, type=Path)
    for action in ('pack', 'verify'):
        sub = commands.add_parser(action)
        sub.add_argument('bundle', type=Path)
        sub.add_argument('base')
        if action == 'verify':
            sub.add_argument('digest')
        sub.add_argument('paths', nargs='+')
    a = parser.parse_args()
    if a.action == 'fixture':
        result = fixture(a.root, a.inputs, read(a.policy), read(a.plan))
    elif a.action == 'metadata':
        result = metadata(read(a.prior), read(a.candidate), read(a.allowed))
    elif a.action == 'pack':
        require(re.fullmatch('[0-9a-f]{40}', a.base) and
                git('rev-parse', 'HEAD^').decode().strip() == a.base, 'wrong parent')
        dest = a.bundle.absolute()
        require(dest.resolve() == dest, 'linked destination')
        with tempfile.TemporaryDirectory(dir=dest.parent) as temp:
            path = Path(temp) / 'source.bundle'
            git('bundle', 'create', path, 'HEAD', '^' + a.base)
            result = verify(path, a.base, a.paths, fingerprint(path)['sha256'], packing=True)
            os.link(path, dest)
    else:
        result = verify(a.bundle, a.base, a.paths, a.digest)
    print(json.dumps(result, sort_keys=True))


if __name__ == '__main__':
    main()
