"""Exact Git delta and stage routing for the qualification CLI."""
from pathlib import Path
import re
import subprocess
import sys


HOST = Path(__file__).resolve().parent / 'host'
RUNNER = {'scripts/qualify.py', 'scripts/affected.py', 'scripts/qualify_guard.py', 'scripts/workflow.py'}


def _paths(names):
    """Match literal, canonical repo-relative names, including deleted files."""
    if not isinstance(names, (list, tuple, set, frozenset)):
        raise ValueError('expected collection of paths')
    seen = set()
    for name in names:
        if not isinstance(name, str) or '\0' in name:
            raise ValueError('invalid path')
        path = Path(name)
        if (path.is_absolute() or not path.parts or '..' in path.parts
                or str(path) != name or name in seen):
            raise ValueError(f'unsafe or duplicate path {name!r}')
        seen.add(name)
    return seen


def changed_paths(base, tree, commit=None, allowed=None):
    """Check a clean, pinned HEAD and optionally require an exact delta."""
    def git(*args):
        return subprocess.check_output(
            ['/usr/bin/git', '--no-replace-objects', *args], timeout=30,
            env={'PATH': '/usr/bin', 'GIT_CONFIG_NOSYSTEM': '1',
                 'GIT_TERMINAL_PROMPT': '0', 'GIT_NO_LAZY_FETCH': '1'})

    if git('rev-parse', '--show-prefix') != b'\n':
        raise ValueError('run at Git root')
    head = git('rev-parse', '--verify', 'HEAD').decode().strip()
    if commit is not None and commit != head:
        raise ValueError('unexpected commit')
    if (not isinstance(base, str) or len(base) != len(head)
            or not re.fullmatch('[a-f0-9]+', base)
            or git('cat-file', '-t', base) != b'commit\n'):
        raise ValueError('expected full base commit')
    if git('rev-parse', head + '^{tree}').decode().strip() != tree:
        raise ValueError('unexpected tree')
    if git('status', '--porcelain', '-uno', '--ignore-submodules=none'):
        raise ValueError('dirty tracked files')
    delta = git('diff', '--no-renames', '--no-ext-diff', '--no-textconv',
                '--ignore-submodules=none', '--name-only', '-z', base, head, '--')
    changes = _paths([name.decode() for name in delta.split(b'\0') if name])
    if allowed is not None and changes != _paths(allowed):
        raise ValueError('unexpected changed paths')
    return changes


def select_stages(changes, dependencies):
    """Select once per stage, in manifest order. Runner changes affect all."""
    changes = _paths(changes)
    selected = []
    for stage, paths in dependencies.items():
        if not isinstance(stage, str) or not stage or not paths:
            raise ValueError('expected named stage with dependencies')
        if changes.intersection(RUNNER | _paths(paths)):
            selected.append(stage)
    return selected


def host_selector(changes, sources=None):
    """Use the same compilation unit as the offline host harness."""
    changes = _paths(changes)
    if sources is None:
        sources = (HOST / 'sources.txt').read_text().splitlines()
    sources = _paths(sources)
    if not sources:
        raise ValueError('empty host source manifest')
    if changes & RUNNER or any(p.startswith('scripts/host/') for p in changes):
        return 'all'
    suites = set()
    for name in sources & changes:
        suite = {'scroll': 'list', 'components': 'swipe'}.get(Path(name).parent.name)
        if suite is None:
            return 'all'
        suites.add(suite)
    return 'all' if len(suites) > 1 else next(iter(suites), None)


def host_command(selector, tree, disk, memory):
    """Offline only. Warming requires an explicit separate operator action."""
    if selector not in ('list', 'swipe', 'all'):
        raise ValueError('invalid host selector')
    if not all(type(v) is int and v > 0 for v in (disk, memory)):
        raise ValueError('expected positive resource minima')
    return [sys.executable, '-B', str(HOST / 'run.py'), selector, '--tree', tree,
            '--min-disk', str(disk), '--min-memory', str(memory)]
