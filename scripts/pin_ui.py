"""Offline development tool for reviewed UI pins. See pin_ui.md."""
import argparse
import difflib
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tarfile

from stage_ui import bounded, MIB, require, snapshot

PATHS = ('ui.lock', 'PKGBUILD', '.SRCINFO')
URL = 'https://codeload.github.com/SmallThingz/ui/tar.gz/'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def inspect(archive, commit, module):
    require(re.fullmatch('[a-f0-9]{40}', commit), 'full UI commit required')
    require(re.fullmatch(r'qt|(?:native/)?applications/[a-z0-9_-]+', module), 'module')
    require(archive.absolute() == archive.resolve() and archive.is_file(), 'archive path')
    with archive.open('rb') as stream:
        raw = bounded(stream, 32 * MIB)
    files = snapshot(raw, commit)
    manifest = {str(k): sha(v) for k, v in files.items() if k.is_relative_to(module)}
    require(manifest, 'missing module')
    return dict(commit=commit, sha256=sha(raw), url=URL + commit, module=module,
                files=manifest, manifest_sha256=sha(json.dumps(manifest, sort_keys=True).encode()))


def render(inputs, old, digest, new, target):
    lock, pkg, info = inputs
    require(lock.rstrip('\n') == f'_ui_commit={old}\n_ui_sha256={digest}', 'previous pin')
    alias = f'smallthingz-ui-{old}.tar.gz'
    source = alias + '::' + URL + old

    def values(field):
        return re.findall(r'^[ \t]*' + field + r' = (.+)$', info, re.M)

    sources, sums = values('source'), values('sha256sums')
    require(len(sources) == len(sums) and sources.count(source) == 1
            and sums[sources.index(source)] == digest and sums.count(digest) == 1
            and info.count(URL) == 1, 'ambiguous .SRCINFO or wrong checksum')
    expected = 2 + values('noextract').count(alias)
    require(info.count(old) == expected and info.count(digest) == 1, 'unexpected pin use')
    info = info.replace(old, new).replace(digest, target)
    if old in pkg or digest in pkg:
        for key, before, after in [('_ui_commit', old, new), ('_ui_sha256', digest, target)]:
            pattern = rf"""^{key}=(['"]?){before}\1$"""
            require(pkg.count(before) == 1 and re.search(pattern, pkg, re.M)
                    and len(re.findall(rf'^{key}=', pkg, re.M)) == 1, 'PKGBUILD pin')
            pkg = pkg.replace(before, after)
    else:
        require('source "${startdir:-$PWD}/ui.lock"' in pkg, 'unsupported PKGBUILD')
    for line in ['_ui_archive="smallthingz-ui-$_ui_commit.tar.gz"',
                 'source+=("$_ui_archive::' + URL + '$_ui_commit")',
                 'sha256sums+=("$_ui_sha256")']:
        require(pkg.splitlines().count(line) == 1, 'unsupported PKGBUILD arrays')
    return [lock.replace(old, new).replace(digest, target), pkg, info]


def update(args, release):
    root = args.repo.absolute()
    require(root == root.resolve() and (root / '.git').is_dir()
            and not (root / '.git').is_symlink(), 'expected existing Git root')
    require(sorted(args.allow) == sorted(PATHS), 'allow exactly the three package files once')
    require(re.fullmatch('[a-f0-9]{40}', args.previous)
            and re.fullmatch('[a-f0-9]{64}', args.previous_sha256), 'previous pin format')
    require(args.sha256 == release['sha256'] and args.manifest == release['manifest_sha256'],
            'archive or module mismatch')

    def git(*cmd, data=None):
        return subprocess.check_output(
            ['/usr/bin/git', '--no-replace-objects', '-c', 'core.fsmonitor=false', *cmd],
            cwd=root, input=data, timeout=30,
            env=dict(PATH='/usr/bin', GIT_CONFIG_NOSYSTEM='1', GIT_ALLOW_PROTOCOL='',
                     GIT_TERMINAL_PROMPT='0', GIT_NO_LAZY_FETCH='1'))

    require(git('rev-parse', '--show-toplevel').decode() == str(root) + '\n'
            and git('rev-parse', 'HEAD').decode() == args.base + '\n', 'wrong Git base')
    before, current = [], []
    for name in PATHS:
        path = root / name
        require(path.is_file() and not path.is_symlink() and path.stat().st_nlink == 1,
                'unsafe target')
        entry = git('ls-tree', 'HEAD', '--', name)
        require(entry.startswith(b'100644 blob ') and
                git('ls-files', '--stage', '--', name) == entry.replace(b' blob ', b' ').replace(
                    b'\t', b' 0\t'), 'untracked or staged target')
        before.append(git('cat-file', 'blob', 'HEAD:' + name).decode())
        current.append(path.read_bytes().decode())
    after = render(before, args.previous, args.previous_sha256, args.commit, args.sha256)
    require(current == before or current == after, 'dirty or partially generated targets')
    if current == after:
        return 'unchanged'
    patch = ''
    for name, src, dst in zip(PATHS, before, after):
        if src != dst:
            require(src.endswith('\n') and '\r' not in src, 'expected LF with final newline')
            patch += ''.join(difflib.unified_diff(src.splitlines(True), dst.splitlines(True),
                                                  'a/' + name, 'b/' + name))
    git('apply', '--check', '-', data=patch.encode())
    if args.apply:
        git('apply', '-', data=patch.encode())
        require(all((root / n).read_bytes() == s.encode() for n, s in zip(PATHS, after)),
                'post-write verification failed')
        return 'applied'
    return patch


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument('archive', type=Path)
    parser.add_argument('commit')
    parser.add_argument('module')
    sub = parser.add_subparsers()
    pin = sub.add_parser('pin', allow_abbrev=False)
    pin.add_argument('--repo', type=Path, required=True)
    for field in ('base', 'previous', 'previous-sha256', 'sha256', 'manifest'):
        pin.add_argument('--' + field, required=True)
    pin.add_argument('--allow', action='append', required=True)
    pin.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    try:
        release = inspect(args.archive, args.commit, args.module)
        if hasattr(args, 'repo'):
            result = update(args, release)
            print(result, end='' if result.endswith('\n') else '\n')
        else:
            print(json.dumps(release, sort_keys=True, indent=2))
    except (ValueError, OSError, EOFError, tarfile.TarError, subprocess.SubprocessError) as exc:
        parser.error(str(exc))


if __name__ == '__main__':
    main()
