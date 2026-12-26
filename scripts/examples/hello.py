"""Synthetic two-stage example. Run from a fresh qualification work directory."""
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile


def check(archive):
    result = subprocess.run([sys.executable, '-I', str(archive), 'Ada'],
                            capture_output=True, check=True, timeout=5)
    if result.stdout != b'Hello, Ada!\n' or result.stderr:
        raise SystemExit('unexpected greeting')
    return result.stdout


if __name__ == '__main__':
    archive = Path('target/hello.pyz')
    if sys.argv[1:] == ['focused']:
        with zipfile.ZipFile(archive, 'x') as app:
            app.writestr(zipfile.ZipInfo('__main__.py'),
                         'import sys\nprint("Hello, " + sys.argv[1] + "!")\n')
        Path('out/focused.txt').write_bytes(check(archive))
    elif sys.argv[1:] == ['release']:
        check(archive)
        shutil.copyfile(archive, 'out/hello.pyz')
    else:
        raise SystemExit('expected focused or release')
