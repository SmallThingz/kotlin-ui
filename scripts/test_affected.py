from contextlib import chdir
import subprocess
import unittest

import affected
import test_qualify


class Routing(unittest.TestCase):
    def test_host(self):
        files = (affected.HOST / 'sources.txt').read_text().splitlines()
        for path, expected in zip(files, ['list', 'swipe', 'list', 'swipe', 'swipe', 'swipe'],
                                  strict=True):
            self.assertEqual(affected.host_selector({path}, files), expected)
        self.assertEqual(affected.host_selector(set(files), files), 'all')
        self.assertEqual(affected.host_selector({'scripts/host/run.py'}, files), 'all')
        self.assertIsNone(affected.host_selector({'README.md'}, files))

    def test_offline_host(self):
        self.assertEqual(affected.host_selector({'scripts/qualify_guard.py'}), 'all')
        self.assertEqual(affected.host_selector({'other'}, ['other']), 'all')
        cmd = affected.host_command('list', 'a'*40, 500, 400)
        self.assertEqual(cmd[-7:], ['list', '--tree', 'a'*40, '--min-disk', '500',
                                    '--min-memory', '400'])
        for selector, disk in [('warm', 500), ('all', True), ('list', 0)]:
            with self.assertRaises(ValueError):
                affected.host_command(selector, 'a'*40, disk, 400)

    def test_runner_forces_host_and_native(self):
        stages = {'focused': ['test'], 'release': ['build']}
        for runner in ('qualify.py', 'qualify_guard.py', 'affected.py', 'workflow.py'):
            with self.subTest(runner=runner):
                changes = {'scripts/' + runner, 'test', 'scroll/position.kt'}
                self.assertEqual(affected.host_selector(changes, ['scroll/position.kt']), 'all')
                self.assertEqual(affected.select_stages(changes, stages), list(stages))

    def test_runner_still_checks_host_sources(self):
        for sources in (['../outside'], ['a', 'a'], ['/absolute']):
            with self.assertRaises(ValueError):
                affected.host_selector({'scripts/workflow.py'}, sources)

    def test_routing(self):
        stages = {'focused': ['shared', 'test'], 'release': ['shared', 'build']}
        select = affected.select_stages
        self.assertEqual(select({'shared', 'build'}, stages), list(stages))
        self.assertEqual(select({'test'}, stages), ['focused'])
        self.assertEqual(select({'test2'}, stages), [])
        for paths in (['../outside'], ['/x'], ['x//y'], ['a', 'a'], 'ab', []):
            with self.assertRaises(ValueError):
                select({'a'}, {'x': paths})


class GitDelta(unittest.TestCase):
    def setUp(self):
        fixture = test_qualify.Qualification()
        fixture.setUp()
        self.addCleanup(fixture.doCleanups)
        self.enterContext(chdir(fixture.root))
        self.root = fixture.root
        self.base = fixture.plan['commit']
        self.tree = fixture.plan['tree']

    def git(self, *args):
        return subprocess.check_output(['git', *args]).decode().strip()

    def test_pins(self):
        check = affected.changed_paths
        with self.assertRaisesRegex(ValueError, 'dirty'):
            check(self.base, self.tree)
        self.git('add', 'file')
        with self.assertRaisesRegex(ValueError, 'dirty'):
            check(self.base, self.tree)
        self.git('restore', '--source=HEAD', '--staged', '--worktree', 'file')
        self.assertEqual(check(self.base, self.tree, self.base, []), set())
        for args in [(self.base[:8], self.tree), ('HEAD', self.tree), (self.tree, self.tree),
                     (self.base, self.base), (self.base, self.tree, self.tree)]:
            with self.assertRaises(ValueError):
                check(*args)
        (self.root / 'subdir').mkdir()
        with chdir('subdir'), self.assertRaisesRegex(ValueError, 'Git root'):
            check(self.base, self.tree)

    def test_rename_and_delta(self):
        new = 'renamed\nfile'
        self.git('mv', 'file', new)
        self.git('add', new)
        self.git('-c', 'user.name=Test', '-c', 'user.email=test@example.org',
                 'commit', '-qm', 'rename')
        check = affected.changed_paths
        tree = self.git('rev-parse', 'HEAD^{tree}')
        head = self.git('rev-parse', 'HEAD')
        self.assertEqual(check(self.base, tree, head, [new, 'file']), {'file', new})
        for paths in ([new], ['file'], [new, 'file', 'other'], [new, 'file', new]):
            with self.assertRaises(ValueError):
                check(self.base, tree, head, paths)


if __name__ == '__main__':
    unittest.main()
