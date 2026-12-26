import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

from qualify import fingerprint

HERE = Path(__file__).resolve().parent


class Pipeline(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.git('init', '-q')
        self.git('commit', '--allow-empty', '-qm', 'base')
        base = self.git('rev-parse', 'HEAD')
        self.name = 'scripts/examples/hello.py'
        self.src = self.root / self.name
        self.src.parent.mkdir(parents=True)
        shutil.copy(HERE / 'examples/hello.py', self.src)
        self.git('add', self.name)
        self.git('commit', '-qm', 'app')
        self.plan = self.root / 'plan'
        shutil.copy(HERE / 'examples/hello.json', self.plan)
        self.policy = dict(base=base, tree=self.git('rev-parse', 'HEAD^{tree}'),
                           commit=self.git('rev-parse', 'HEAD'), allowed=[self.name],
                           plan=fingerprint(self.plan), disk=1, memory=1, seconds=10,
                           full=False, guard=True, environment='test')

    def git(self, *args):
        return subprocess.check_output(['git', '-c', 'user.name=Test', '-c',
                                        'user.email=test@example.org', *args],
                                       cwd=self.root).decode().strip()

    def call(self, expected, *flags, **changes):
        (self.root / 'policy').write_text(json.dumps(self.policy | changes))
        cmd = [sys.executable, '-B', str(HERE / 'qualify.py'), 'plan', 'store',
               '--policy', 'policy', *flags]
        proc = subprocess.run(cmd, cwd=self.root, capture_output=True, timeout=25)
        data = json.loads(proc.stdout)
        self.assertEqual(data['status'], expected, data)
        self.assertEqual(proc.returncode, int(expected == 'failed'))
        self.attempt = Path(data['directory'])
        self.assertEqual(json.loads((self.attempt / 'receipt.json').read_bytes()), data)
        return data

    def test_hello_resume(self):
        passed = self.call('passed', '--hello')
        original = self.attempt
        self.assertEqual(set(passed['steps']), {'focused', 'release'})
        app = original / 'artifacts/release/hello.pyz'
        self.assertEqual(subprocess.check_output([sys.executable, '-I', app, 'Ada']), b'Hello, Ada!\n')
        self.assertEqual(self.call('reused', '--hello')['origin'], str(original / 'receipt.json'))
        app.write_bytes(b'broken')
        self.call('passed', '--hello')
        (self.attempt / 'raw.log').write_bytes(b'changed')
        self.call('passed', '--hello')
        self.assertEqual(app.read_bytes(), b'broken')

    def test_output_contract(self):
        from workflow import collect
        out = self.root / 'out'
        out.mkdir()
        file = out / 'declared'
        file.write_bytes(b'test')
        extra = out / 'extra'
        extra.write_bytes(b'extra')
        for expected in [['declared'], ['missing']]:
            with self.assertRaises(ValueError):
                collect(self.root, self.root, expected, 'focused', {})
        extra.rename(self.root / 'extra')
        extra.symlink_to(file)
        with self.assertRaises(ValueError):
            collect(self.root, self.root, ['declared', 'extra'], 'focused', {})
        self.assertEqual(file.read_bytes(), b'test')

    def test_pinned_consumer(self):
        first = self.call('passed', '--hello')
        producer = self.attempt
        other = producer.parent / 'run-000'
        shutil.copytree(producer, other)
        artifact = 'release/hello.pyz'
        ref = dict(key=first['key'], artifact=artifact)
        plan = json.loads(self.plan.read_bytes())
        plan['inputs'] = {'app': first['artifacts'][artifact]}
        self.plan.write_text(json.dumps(plan))
        self.policy.update(plan=fingerprint(self.plan), consumers={'app': ref})
        result = self.call('planned', '--preview')
        self.assertEqual(result['producers']['app'], str(other / 'receipt.json'))
        self.assertEqual(fingerprint(self.attempt / 'work/inputs/app'), plan['inputs']['app'])
        self.assertFalse((self.attempt / 'work/target').exists())
        (other / 'artifacts/extra').touch()
        result = self.call('planned', '--preview')
        self.assertEqual(result['producers']['app'], str(producer / 'receipt.json'))
        for change in [dict(key='0' * 64), dict(artifact='../bad'), dict(artifact='focused/focused.txt')]:
            self.call('failed', '--preview', consumers={'app': ref | change})
        (producer / 'artifacts/focused/focused.txt').write_text('changed')
        (self.root / 'app').write_bytes((producer / 'artifacts' / artifact).read_bytes())
        self.call('failed', '--preview')

    def test_review(self):
        for change in [dict(allowed=[]), dict(commit=None), dict(guard=1), dict(memory=0),
                       dict(disk=10**21), dict(plan={}), dict(full=1), dict(seconds=-1)]:
            self.call('failed', '--hello', **change)
        self.call('failed', '--trusted-local')
        self.call('skipped', base=self.policy['commit'], allowed=[])
        self.call('planned', '--preview', base=self.policy['commit'], allowed=[], full=True)
        self.src.write_text('dirty')
        self.call('failed', '--hello')

    def test_fixtures(self):
        row = dict(source='flag', target='/config/flag', mode='ro', type='file')
        flag = self.root / 'flag'
        flag.write_text('test')
        plan = json.loads(self.plan.read_bytes())
        plan.update(inputs={'flag': fingerprint(flag)}, mounts=[row])
        self.plan.write_text(json.dumps(plan))
        self.policy.update(plan=fingerprint(self.plan), mounts=[row])
        self.call('failed', '--preview', mounts=[])
        self.call('failed', '--hello')
        result = self.call('planned', '--preview')
        self.assertEqual(result['binds'][-1], '/work/fixtures/config/flag')
        self.assertTrue((self.attempt / 'work/fixtures/config/flag').is_file())
        flag.write_text('bad')
        self.call('failed', '--preview')

    def test_native_fixture_launch(self):
        from qualify import command
        probe = self.root / 'probe'
        probe.mkdir()
        argv, env = command(probe, ['/usr/bin/true'], False)
        try:
            available = subprocess.run(argv, env=env, cwd=probe, capture_output=True,
                                       timeout=10).returncode == 0
        except FileNotFoundError:
            available = False
        flag = self.root / 'flag'
        flag.write_bytes(b'private-test')
        flag.chmod(0o600)
        plan = json.loads(self.plan.read_bytes())
        plan.update(inputs={'flag': fingerprint(flag)}, mounts=[
            dict(source='flag', target='/config/flag', mode='ro', type='file')])
        plan['focused'].update(argv=['/bin/sh', '-ec',
            'echo focused-start; f=/work/fixtures/config/flag; '
            'test "$(cat "$f")" = private-test; '
            'if (echo bad > "$f"); then exit 1; fi; '
            'cp "$f" target/warm; cp target/warm out/focused.txt'])
        plan['release'].update(argv=['/usr/bin/cp', 'target/warm', 'out/result'],
                               outputs=['result'])
        self.plan.write_text(json.dumps(plan))
        self.policy.update(plan=fingerprint(self.plan), mounts=[
            dict(source='flag', target='/config/flag', mode='ro', type='file')])
        result = self.call('passed' if available else 'failed')
        self.assertFalse(result['hello'])
        self.assertEqual(result['binds'][-1], '/work/fixtures/config/flag')
        self.assertEqual(flag.read_bytes(), b'private-test')
        log = (self.attempt / 'raw.log').read_bytes()
        if not available:
            self.assertEqual(result['stage'], 'focused')
            self.assertNotIn('release', result['steps'])
            self.assertNotIn(b'focused-start', log)
            self.assertFalse((self.attempt / 'artifacts').exists())
            self.assertIn('bwrap', str(log) + result['error'])
            return
        self.assertIn(b'focused-start', log)
        self.assertEqual((self.attempt / 'artifacts/release/result').read_bytes(),
                         b'private-test')
        self.call('reused')

    def test_metadata(self):
        prior = dict(buildtool='a', deps=[], options=[])
        plan = json.loads(self.plan.read_bytes())
        plan.update(metadata=prior | dict(buildtool='b'))
        self.plan.write_text(json.dumps(plan))
        self.policy.update(plan=fingerprint(self.plan), metadata=prior)
        self.call('failed', '--preview', transition={})
        self.call('planned', '--preview', transition={'buildtool': ['a', 'b']})

    def test_no_fallback(self):
        plan = json.loads(self.plan.read_bytes())
        plan['focused']['argv'] = ['sh', '-c', 'exit 7']
        self.plan.write_text(json.dumps(plan))
        self.policy.update(plan=fingerprint(self.plan))
        self.call('failed', '--hello')
        result = self.call('failed')
        self.assertEqual(result['stage'], 'focused')
        self.assertNotIn('release', result['steps'])
        self.assertFalse((self.attempt / 'artifacts').exists())


if __name__ == '__main__':
    unittest.main()
