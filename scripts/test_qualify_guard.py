import os
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from qualify_guard import fixture, fixture_args, metadata


class Guard(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name)
        self.root = self.repo / 'root'
        self.inputs = self.repo / 'inputs'
        self.root.mkdir()
        self.inputs.mkdir()
        (self.inputs / 'data').touch()
        self.policy = [dict(source='data', target='/file', type='file', mode='ro')]
        self.old = dict(buildtool='a', deps=['lib'], options=['x'])

    def test_precreated_mixed_mounts(self):
        src = self.inputs / 'dir'
        src.mkdir()
        (src / 'item').write_text('synthetic')
        self.policy[0]['target'] = '/a/file'
        self.policy.append(dict(source='dir', target='/a/list', type='directory', mode='ro'))
        args = fixture_args(self.repo, self.policy, self.policy)
        tree = self.repo / 'fixtures'
        self.assertTrue((tree / 'a/list').is_dir())
        self.assertEqual((tree / 'a/file').read_bytes(), b'')
        self.assertEqual(args, [
            '--dir', '/work/fixtures', '--ro-bind', str(tree), '/work/fixtures',
            '--ro-bind', str(self.inputs / 'data'), '/work/fixtures/a/file',
            '--ro-bind', str(src), '/work/fixtures/a/list'])
        with self.assertRaises(FileExistsError):
            fixture_args(self.repo, self.policy, self.policy)

    def test_preexisting_fixture_link(self):
        (self.repo / 'fixtures').symlink_to(self.root)
        with self.assertRaises(FileExistsError):
            fixture_args(self.repo, self.policy, self.policy)
        self.assertFalse(list(self.root.iterdir()))

    def test_reject_unreviewed_plan(self):
        with self.assertRaisesRegex(ValueError, 'unapproved mounts'):
            fixture_args(self.repo, self.policy, [dict(self.policy[0], target='/other')])
        self.assertFalse(list((self.repo / 'fixtures').iterdir()))

    def test_shadowed_mounts(self):
        for target in ('/file', '/file/child'):
            pair = self.policy + [dict(self.policy[0], target=target)]
            for plan in (pair, pair[::-1]):
                with self.assertRaisesRegex(ValueError, 'shadowed'):
                    fixture(self.root, self.inputs, plan, plan)

    def test_reject_aliases_and_malformed_rows(self):
        for change in (dict(target='/'), dict(target='/a/./b'), dict(target='/a//b'),
                       dict(target=0), dict(source=None), dict(source='../inputs/data'),
                       dict(target='/a\0b'), dict(mode='rw'), dict(extra='no')):
            plan = [dict(self.policy[0], **change)]
            with self.subTest(change=change), self.assertRaises(ValueError):
                fixture(self.root, self.inputs, plan, plan)

    def test_linked_file(self):
        (self.root / 'file').touch()
        (self.repo / 'other').hardlink_to(self.inputs / 'data')
        with self.assertRaisesRegex(ValueError, 'hard-linked'):
            self.check()

    def test_unsafe_nested_entries(self):
        (self.root / 'file').mkdir()
        directory = self.inputs / 'dir'
        directory.mkdir()
        self.policy[0].update(source='dir', type='directory')
        node = directory / 'node'
        for create in (lambda: node.symlink_to(self.inputs / 'data'),
                       lambda: node.hardlink_to(self.inputs / 'data'),
                       lambda: os.mkfifo(node)):
            create()
            with self.assertRaisesRegex(ValueError, 'unsafe directory entry'):
                self.check()
            node.unlink()


    def check(self):
        return fixture(self.root, self.inputs, self.policy, self.policy)

    def test_missing_before_readonly_root(self):
        with self.assertRaisesRegex(ValueError, 'missing'):
            self.check()
        (self.root / 'file').touch()
        self.assertEqual(self.check()['argv'], ['--ro-bind', str(self.root), '/',
                         '--ro-bind', str(self.inputs / 'data'), '/file'])

    def test_escape_and_links(self):
        for target in ['/../inputs/data', '//tmp']:
            self.policy[0]['target'] = target
            with self.assertRaises(ValueError):
                self.check()
        self.policy[0]['target'] = '/file'
        (self.root / 'file').symlink_to(self.inputs / 'data')
        with self.assertRaises(ValueError):
            self.check()

    def test_type_and_mode(self):
        (self.root / 'file').mkdir()
        with self.assertRaises(ValueError):
            self.check()
        self.policy[0].update(mode='rw', type='directory')
        with self.assertRaisesRegex(ValueError, 'invalid bind'):
            self.check()

    def test_unexpected_metadata(self):
        for key in ('deps', 'options', 'extra'):
            with self.assertRaises(ValueError):
                metadata(self.old, dict(self.old, **{key: []}), {key: [self.old.get(key), []]})

    def test_exact_delta(self):
        new = dict(self.old, buildtool='b')
        delta = dict(buildtool=['a', 'b'])
        self.assertEqual(metadata(self.old, new, delta),
                         dict(prior=self.old, candidate=new, delta=delta))

    def test_bundle(self):
        def git(*args):
            return subprocess.check_output(['git', '-c', 'user.name=Test', '-c',
                'user.email=test@example.invalid', *args], cwd=self.repo).decode().strip()

        def cli(*args, fail=False):
            p = subprocess.run([sys.executable, Path(__file__).with_name('qualify_guard.py').absolute(),
                                *args], cwd=self.repo, capture_output=True)
            self.assertEqual(bool(p.returncode), fail, p.stderr)
            return p.stderr if fail else json.loads(p.stdout)

        git('init', '-q')
        git('commit', '--allow-empty', '-qm', 'base')
        base = git('rev-parse', 'HEAD')
        (self.repo / 'code').write_text('synthetic')
        git('add', 'code')
        git('commit', '-qm', 'change')
        pack = ('pack', 'source.bundle', base, 'code')
        receipt = cli(*pack)
        digest = receipt['bundle']['sha256']
        self.assertIn(b'FileExistsError', cli(*pack, fail=True))
        verify = ('verify', 'source.bundle', base, digest)
        self.assertIn(b'wrong checkout', cli(*verify, 'code', fail=True))
        tip = git('rev-parse', 'HEAD')
        self.assertIn(b'wrong bundle prerequisite',
                      cli('verify', 'source.bundle', tip, digest, 'code', fail=True))
        git('checkout', '-q', '--detach', base)
        self.assertIn(b'path delta', cli(*verify, 'other', fail=True))
        self.assertEqual(cli(*verify, 'code'), receipt)
        self.assertEqual(git('rev-parse', 'HEAD'), base)
        self.assertFalse((self.repo / 'code').exists())
        self.assertIn(b'digest mismatch', cli(*verify[:3], '0'*64, 'code', fail=True))


if __name__ == '__main__':
    unittest.main()
