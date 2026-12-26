import argparse
import io
from pathlib import Path
import subprocess
import tarfile
import tempfile
import unittest

from pin_ui import inspect, update, PATHS, URL


class PinTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = self.root = Path(tmp.name)
        self.archive = root / 'source.gz'
        new, old, digest = 'b'*40, 'a'*40, 'c'*64
        with tarfile.open(self.archive, 'w:gz') as tar:
            item = tarfile.TarInfo('ui-' + new + '/qt/file')
            item.size = 2
            tar.addfile(item, io.BytesIO(b'ok'))
        self.release = inspect(self.archive, new, 'qt')
        lock = f'_ui_commit={old}\n_ui_sha256={digest}\n'
        pkg = ('_ui_archive="smallthingz-ui-$_ui_commit.tar.gz"\n'
               'source+=("$_ui_archive::' + URL + '$_ui_commit")\n'
               'sha256sums+=("$_ui_sha256")\ncheck() { make test; }\n')
        alias = f'smallthingz-ui-{old}.tar.gz'
        info = (f'pkgbase = demo\n\tnoextract = {alias}\n\tsource = other\n'
                f'\tsource = {alias}::{URL}{old}\n\tsha256sums = {"d"*64}\n'
                f'\tsha256sums = {digest}\npkgname = demo\n')
        self.original = [lock, lock + pkg, info]
        for name, data in zip(PATHS, self.original):
            (root / name).write_text(data)
        self.git('init', '-q')
        self.git('add', *PATHS)
        self.commit()
        self.args = argparse.Namespace(repo=root, base=self.git('rev-parse', 'HEAD'),
            previous=old, previous_sha256=digest, commit=new, sha256=self.release['sha256'],
            manifest=self.release['manifest_sha256'], allow=list(PATHS), apply=False)

    def git(self, *cmd):
        return subprocess.check_output(['git', *cmd], cwd=self.root).decode().strip()

    def commit(self):
        self.git('-c', 'user.name=test', '-c', 'user.email=test@example.org',
                 'commit', '-qam', 'fixture')

    def read(self):
        return [(self.root / name).read_text() for name in PATHS]

    def test_apply(self):
        patch = update(self.args, self.release)
        self.assertEqual(self.read(), self.original)
        self.assertEqual(patch, update(self.args, self.release))
        self.args.apply = True
        self.assertEqual(update(self.args, self.release), 'applied')
        self.assertEqual(self.read(), [s.replace('a'*40, 'b'*40).replace('c'*64, self.args.sha256)
                                       for s in self.original])
        def stats():
            return [(p.stat().st_ino, p.stat().st_mtime_ns) for p in map(self.root.joinpath, PATHS)]
        before = stats()
        self.assertEqual(update(self.args, self.release), 'unchanged')
        self.assertEqual(before, stats())

    def test_lock_driven(self):
        pkg = self.root / 'PKGBUILD'
        pkg.write_text(self.original[1].replace(self.original[0],
                       'source "${startdir:-$PWD}/ui.lock" || return 1\n'))
        self.commit()
        self.args.base = self.git('rev-parse', 'HEAD')
        self.assertNotIn('a/PKGBUILD', update(self.args, self.release))

    def test_guards(self):
        for key, value in [('previous', 'd'*40), ('previous_sha256', 'f'*64),
                           ('base', '0'*40), ('manifest', '0'*64), ('sha256', '0'*64),
                           ('allow', [*PATHS, 'src/private']), ('allow', [*PATHS, 'ui.lock'])]:
            args = argparse.Namespace(**(vars(self.args) | {key: value, 'apply': True}))
            with self.subTest(key=key), self.assertRaises(ValueError):
                update(args, self.release)
            self.assertEqual(self.read(), self.original)

    def test_corruption(self):
        self.archive.write_bytes(self.archive.read_bytes()[:-4])
        with self.assertRaises(EOFError):
            inspect(self.archive, self.args.commit, 'qt')

    def test_symlink(self):
        path = self.root / '.SRCINFO'
        outside = self.root / 'private'
        path.rename(outside)
        path.symlink_to(outside)
        self.args.apply = True
        with self.assertRaises(ValueError):
            update(self.args, self.release)
        self.assertEqual(self.read(), self.original)

    def test_wrong_slot(self):
        (self.root / '.SRCINFO').write_text(self.original[2].replace('d'*64, 'c'*64))
        self.commit()
        self.args.base = self.git('rev-parse', 'HEAD')
        with self.assertRaises(ValueError):
            update(self.args, self.release)


if __name__ == '__main__':
    unittest.main()
