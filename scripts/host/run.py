"""Focused JVM qualification. Only 'warm' allows Maven resolution."""
import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET

os.chdir(Path(__file__).resolve().parent)
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('mode', choices=['warm', 'compile', 'list', 'swipe', 'all'])
parser.add_argument('--tree', required=True, help='reviewed full Git tree ID')
parser.add_argument('--min-disk', type=int, required=True, help='free bytes')
parser.add_argument('--min-memory', type=int, required=True, help='available bytes')
options = parser.parse_args()
mode = options.mode
sys.path.insert(0, str(Path.cwd().parent))
from qualify import resources
tests = dict(list='smallthingz.ui.scroll.NativePendingListPositionTest',
             swipe='smallthingz.ui.components.NativeSwipeDismissLayoutTest')
selected = tests if mode == 'all' else {k:v for k,v in tests.items() if mode == k}
out = Path('build/receipts')
out.mkdir(parents=True, exist_ok=True)
mutex = (out / '.lock').open('a')
fcntl.flock(mutex, fcntl.LOCK_EX)
state = dict.fromkeys(['warm', 'compile', 'list', 'robolectric35', 'device', 'androidBuild'], 'not-run')
state['mode'] = mode

def record(name, data):
    key = hashlib.sha256(data).hexdigest()
    path = folder / key / name
    path.parent.mkdir(exist_ok=True)
    state.setdefault('files', {})[name] = str(path.relative_to(folder))
    save(path, data)

def save(path, data):
    if not path.exists() or path.read_bytes() != data:
        path.write_bytes(data)

def invoke(*args):
    command = ['gradle', '--max-workers=4', '--no-configuration-cache', '--console=plain',
               '--dependency-verification=strict']
    if mode != 'warm':
        command.append('--offline')
    result = subprocess.run(command + list(args), stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    record(args[0] + '.log', result.stdout)
    print(result.stdout.decode(errors='replace'))
    result.check_returncode()

paths = [Path(p) for p in ['sources.txt','build.gradle','settings.gradle','gradle.lockfile',
                          'gradle/verification-metadata.xml','run.py','../qualify.py']]
paths.extend(Path('../..') / p for p in Path('sources.txt').read_text().splitlines())
inputs = {str(p): hashlib.sha256(p.read_bytes()).hexdigest() for p in paths}
inputs['tree'] = options.tree
digest = hashlib.sha256(json.dumps(inputs).encode()).hexdigest()
folder = out / digest / mode
folder.mkdir(parents=True, exist_ok=True)
state['inputs'] = inputs
phase = 'source'
try:
    root = Path.cwd().parents[1]
    def git(*args):
        return subprocess.check_output(['git', '--no-replace-objects', *args], cwd=root)
    tree = git('write-tree').decode().strip()
    if tree != options.tree:
        raise SystemExit('Unexpected index tree')
    for path in paths:
        name = path.absolute().resolve().relative_to(root).as_posix()
        if path.is_symlink() or git('show', tree + ':' + name) != path.read_bytes():
            raise SystemExit('Unexpected input ' + name)
    state['source'] = 'pass'
    phase = 'guard'
    state['minimum'] = dict(memory=options.min_memory, disk=options.min_disk)
    state['available'] = resources(out)
    for key, minimum in state['minimum'].items():
        if not 0 < minimum <= state['available'][key]:
            raise SystemExit('Invalid or unmet minimum for ' + key)
    state['guard'] = 'pass'
    phase = 'warm' if mode == 'warm' else 'compile'
    invoke('warm' if mode == 'warm' else 'hostCompile')
    state[phase] = 'pass'
    if selected:
        phase = 'testTask'
        directory = Path('build/test-results/test')
        before = {p: p.stat().st_mtime_ns for p in directory.glob('TEST-*.xml')}
        succeeded = False
        try:
            invoke('test', *[a for name in selected.values() for a in ('--tests', name)])
            succeeded = True
        finally:
            for name in selected.values():
                xml = Path('build/test-results/test') / ('TEST-' + name + '.xml')
                if xml.exists() and (succeeded or before.get(xml) != xml.stat().st_mtime_ns):
                    record(xml.name, xml.read_bytes())
        for key, name in selected.items():
            phase = 'robolectric35' if key == 'swipe' else key
            suite = ET.parse(Path('build/test-results/test') / ('TEST-' + name + '.xml')).getroot()
            cases = suite.findall('testcase')
            if (not cases or suite.get('name') != name or len(cases) != int(suite.attrib['tests'])
                    or any(int(suite.attrib[k]) for k in ('errors', 'failures', 'skipped'))):
                raise SystemExit('Incomplete test suite ' + name)
            state[phase] = 'pass'
            state[phase + 'Count'] = len(cases)
except BaseException:
    state[phase] = 'failed'
    raise
finally:
    report = json.dumps(state, indent=2).encode()
    save(folder / (hashlib.sha256(report).hexdigest() + '.json'), report)
    save(folder / 'status.json', report)
    print(folder, {k:v for k,v in state.items() if k != 'inputs'})
