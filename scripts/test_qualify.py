import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest

from qualify import command


class Qualification(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.store = self.root / 'store'

        def git(*args):
            return subprocess.check_output(['git', *args], cwd=self.root).decode().strip()

        git('init', '-q')
        (self.root / 'file').write_bytes(b'abc')
        git('add', 'file')
        git('-c', 'user.name=Test', '-c', 'user.email=test@example.org', 'commit', '-qm', 'test')
        (self.root / 'file').write_bytes(b'dirty')
        self.data = b'\0\xff\n'
        (self.root / 'input').write_bytes(self.data)
        self.plan = dict(commit=git('rev-parse', 'HEAD'), tree=git('rev-parse', 'HEAD^{tree}'),
                         paths=['file'], inputs={'input': self.digest(self.data)}, guard=True,
                         disk=1, memory=1, seconds=10, outputs=['file'],
                         argv=['sh', '-ec', 'cat src/file inputs/input > out/file'])

    def digest(self, data):
        return dict(size=len(data), sha256=hashlib.sha256(data).hexdigest())

    def start(self):
        (self.root / 'plan').write_text(json.dumps(self.plan))
        return subprocess.Popen([sys.executable, str(Path(__file__).with_name('qualify.py').resolve()),
                                 'plan', 'store', '--trusted-local'], cwd=self.root,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE)

    def finish(self, child, status):
        data = json.loads(child.communicate(timeout=15)[0])
        self.assertEqual(data['status'], status, data)
        self.assertEqual(child.returncode, int(status == 'failed'))
        self.attempt = Path(data['directory'])
        self.assertEqual(json.loads((self.attempt / 'receipt.json').read_text()), data)
        return data

    def test_preflight(self):
        original = self.plan.copy()
        for change in [dict(guard=False), dict(guard='false'), dict(tree='bad'), dict(commit='bad'),
                       dict(memory=10**20), dict(disk=10**20), dict(paths=['../file']),
                       dict(outputs=['/etc/test']), dict(outputs=['../escape'])]:
            self.plan = original | change
            self.assertEqual(self.finish(self.start(), 'failed')['stage'], 'preflight')
        self.plan = original
        for data in [b'xxx', b'']:
            (self.root / 'input').write_bytes(data)
            self.assertEqual(self.finish(self.start(), 'failed')['stage'], 'preflight')

    def test_links(self):
        (self.root / 'link').symlink_to('input')
        self.plan['inputs'] = {'link': self.digest(self.data)}
        self.assertEqual(self.finish(self.start(), 'failed')['stage'], 'preflight')
        self.plan['inputs'] = {}
        self.plan['argv'] = ['ln', '-s', '../src/file', 'out/file']
        self.assertEqual(self.finish(self.start(), 'failed')['stage'], 'qualify')

    def test_resume(self):
        first = self.finish(self.start(), 'passed')
        artifact = self.attempt / 'artifacts/file'
        self.assertEqual(first['artifacts']['file'], self.digest(b'abc' + self.data))
        old = self.attempt
        self.assertEqual(self.finish(self.start(), 'reused')['origin'], str(old / 'receipt.json'))
        self.assertFalse((self.attempt / 'work/out').exists())
        artifact.write_bytes(b'broken')
        self.finish(self.start(), 'passed')
        self.assertEqual(artifact.read_bytes(), b'broken')

    def test_raw_failure(self):
        self.plan['argv'] = ['sh', '-c', 'printf bad >&2; exit 7']
        self.assertEqual(self.finish(self.start(), 'failed')['exit'], 7)
        self.assertEqual((self.attempt / 'raw.log').read_bytes(), b'bad')

    def test_interrupt_and_owner(self):
        self.plan['argv'] = ['sh', '-c', 'sleep 30 & echo $! > out/pid; wait']
        with subprocess.Popen(['sleep', '6']) as other, self.start() as child:
            try:
                for _ in range(200):
                    pidfile = next(self.store.glob('run-*/work/out/pid'), None)
                    if pidfile and pidfile.stat().st_size:
                        break
                    time.sleep(.02)
                pid = int(pidfile.read_text())
                self.assertEqual(self.finish(self.start(), 'failed')['stage'], 'preflight')
                child.terminate()
                self.assertIn('InterruptedError', self.finish(child, 'failed')['error'])
                stat = Path(f'/proc/{pid}/stat')
                if stat.exists():
                    self.assertEqual(stat.read_text().split()[2], 'Z')
                self.assertIsNone(other.poll())
            finally:
                other.terminate()
                if child.poll() is None:
                    child.terminate()

    def test_timeout(self):
        self.plan.update(seconds=1, argv=['sleep', '30'])
        self.assertIn('TimeoutError', self.finish(self.start(), 'failed')['error'])

    def test_store_bounds(self):
        self.store.mkdir(mode=0o755)
        self.store.chmod(0o755)
        with self.start() as child:
            self.assertIn(b'private and owned', child.communicate(timeout=3)[1])
        self.assertFalse(list(self.store.iterdir()))

    def test_bind_policy(self):
        cmd, env = command(self.root, ['true'], False)
        self.assertEqual([cmd[i+2] for i, a in enumerate(cmd) if a == '--bind'],
                         ['/work/home', '/work/tmp', '/work/out'])
        for name in ('src', 'inputs'):
            self.assertTrue((self.root / name).is_dir())
            self.assertEqual(cmd[cmd.index(str(self.root / name))-1], '--ro-bind')
        self.assertNotIn('SSH_AUTH_SOCK', env)


if __name__ == '__main__':
    unittest.main()
