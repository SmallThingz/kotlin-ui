"""Run with python3 -B scripts/test_replay.py /absolute/path/to/evidence."""
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = None


class Replay(unittest.TestCase):
    def setUp(self):
        if EVIDENCE is None:
            self.skipTest('run test_replay.py with the absolute WM55 evidence directory')
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.store = Path(tmp.name) / 'store'
        self.evidence = Path(tmp.name) / 'evidence'
        self.evidence.mkdir()
        shutil.copyfile(EVIDENCE / 'receipt.json', self.evidence / 'receipt.json')
        shutil.copytree(EVIDENCE / 'artifacts', self.evidence / 'artifacts', symlinks=True)

    def check_cli(self, expected, *options, spec='tests/session/wm55.json',
                  policy='tests/session/wm55-policy.json'):
        cmd = [sys.executable, '-B', 'scripts/qualify.py', spec,
               str(self.store), '--policy', policy,
               '--evidence', str(self.evidence), *options]
        proc = subprocess.run(cmd, cwd=ROOT, capture_output=True, timeout=30)
        self.assertEqual(proc.returncode, int(expected == 'failed'), proc.stderr)
        result = json.loads(proc.stdout)
        self.assertEqual(result['status'], expected, result)
        receipt = Path(result['directory']) / 'receipt.json'
        self.assertEqual(json.loads(receipt.read_bytes()), result)
        return receipt, result

    def test_preview_then_replay_and_resume(self):
        self.check_cli('planned', '--preview')
        origin, _ = self.check_cli('passed')
        _, hit = self.check_cli('reused')
        self.assertEqual(hit['origin'], str(origin))
        trace = self.evidence / 'artifacts/logs/source.trace'
        self.assertEqual(trace.resolve(), trace)
        data = trace.read_bytes()
        self.assertTrue(data)
        trace.write_bytes(bytes([data[0] ^ 1]) + data[1:])
        self.check_cli('failed')

    def test_linked_input_after_pass(self):
        self.check_cli('passed')
        trace = self.evidence / 'artifacts/logs/source.trace'
        moved = self.evidence / 'original'
        trace.rename(moved)
        trace.symlink_to(moved)
        self.check_cli('failed')

    def test_no_mounts_in_replay(self):
        policy = json.loads((ROOT / 'tests/session/wm55-policy.json').read_bytes())
        policy['mounts'] = [dict(source='app', target='/wm', mode='ro', type='file')]
        path = self.evidence / 'policy.json'
        path.write_text(json.dumps(policy))
        _, result = self.check_cli('failed', policy=path)
        self.assertEqual(result['stage'], 'preflight')

    def test_subset_and_corrupt_report(self):
        original, full = self.check_cli('passed')
        self.assertFalse(full['baseline_sandbox'])
        log = original.parent / 'raw.log'
        log.write_text('{}')
        fresh, _ = self.check_cli('passed')
        self.assertNotEqual(original, fresh)
        self.assertEqual(log.read_text(), '{}')
        policy = json.loads((ROOT / 'tests/session/wm55-policy.json').read_bytes())
        spec = self.evidence.parent / 'focus.json'
        spec.write_text('{"version":1,"focus":{"target":30}}')
        self.check_cli('failed', spec=spec)
        policy['spec'] = hashlib.sha256(spec.read_bytes()).hexdigest()
        path = self.evidence.parent / 'policy.json'
        path.write_text(json.dumps(policy))
        receipt, subset = self.check_cli('passed', spec=spec, policy=path)
        self.assertNotEqual(full['key'], subset['key'])
        raw = json.loads((receipt.parent / 'raw.log').read_bytes())
        self.assertEqual(raw['focus'], {'target': 30})
        self.assertNotIn('drag', raw)
        self.check_cli('reused', spec=spec, policy=path)

    def test_receipt_pin_mismatch(self):
        # Preserve JSON semantics while changing the independently pinned bytes.
        receipt = self.evidence / 'receipt.json'
        receipt.write_bytes(receipt.read_bytes() + b' ')
        self.check_cli('failed')

    def test_refuse_local_mode(self):
        self.check_cli('failed', '--trusted-local')


if __name__ == '__main__':
    if len(sys.argv) != 2 or not Path(sys.argv[1]).is_absolute():
        sys.exit(__doc__)
    EVIDENCE = Path(sys.argv.pop())
    unittest.main(verbosity=2)
