# Developer workflow

Use a trusted, clean Linux checkout and a private, credential-free Gradle
home on the same filesystem. Review the exact commit and tree independently.
The host runner checks the index tree and working input bytes and records
source, resource, compile and selector results together. The byte minima
below are examples, sampled before Gradle starts, not enforced quotas.
See [tool versions and coverage](host/README.md).

```sh
git rev-parse HEAD 'HEAD^{tree}'
# Set tree to the reviewed full tree ID.
host_check() {
    python3 -B scripts/host/run.py "$1" --tree "$tree" \
        --min-disk 4294967296 --min-memory 3221225472
}
python3 -B -m unittest discover -s scripts -p 'test_*ui.py' &&
python3 -B scripts/test_qualify.py &&
host_check warm && host_check all
```

Keep the same cache. Repeat just `host_check list`, `host_check swipe`,
`host_check compile` or `host_check all` offline. Check the exit code and
the printed status file before proceeding. For downstream packaging use
[pin review](pin_ui.md) with the exact published archive and reviewed
hashes. Stop at the dry run unless a working-tree edit is intended.
Use [verified staging](../docs/verified-ui.md) to extract reviewed sources.
For additional build or test commands use the guarded plan below. A failed
namespace setup stops the stage. Never retry automatically with host access.

## Local stage qualification

Linux, Python 3.11+, Git, Bubblewrap. Development only. From the target Git
root, save a reviewed JSON plan and run the helper by absolute path.
This example qualifies a byte copy with a pinned source and an external
input. Run it in the shared UI checkout with a fresh private store.

```sh
tool="$PWD/scripts/qualify.py"
store=$(mktemp -d)
python3 - <<'PY' > "$store/plan.json"
import hashlib, json, pathlib, subprocess
def rev(ref):
    return subprocess.check_output(['git','rev-parse',ref]).decode().strip()
data = pathlib.Path('LICENSE.txt').read_bytes()
print(json.dumps(dict(
    guard=True, commit=rev('HEAD'), tree=rev('HEAD^{tree}'),
    paths=['README.md'], inputs={'LICENSE.txt': dict(
        size=len(data), sha256=hashlib.sha256(data).hexdigest())},
    disk=1048576, memory=16777216, seconds=30,
    argv=['cp','src/README.md','out/copy'], outputs=['copy'])))
PY
python3 "$tool" "$store/plan.json" "$store"
```

Use separate plans for builds and tests. Set guard to the boolean result
of the upstream check. List individual tracked files relative to the Git
root. Only committed regular blobs are staged under src. Explicit inputs
come from the working directory and appear under inputs. Paths must be
canonical and link-free. Write results under out. Disk and available
memory minima are bytes, sampled before staging. Include staging costs.
Use a pinned toolchain host and separate private store per environment.
The cache key covers the plan, helper bytes and execution mode. Host
tool changes require a new store. Include changing dependencies in inputs.

Read the JSON on stdout. Exit zero means passed or reused. Follow origin
on reuse to the passing receipt. Its sibling artifacts directory holds
the preserved outputs. A changed or missing artifact invalidates reuse.
Every admitted attempt keeps its work, raw.log and receipt.json. Concurrent
use of one store fails fast. Budget space for retained attempts. A hard
kill or full filesystem can leave an incomplete attempt which cannot pass.

Only use trusted plans, sources and stores. Never include secrets. The
default isolates networking and mounts only system tool directories and
staged source and inputs read-only, with private home, tmp and out writable.
No automatic fallback. Explicit --trusted-local runs directly on the host
with private working paths but full caller access. Use only for cooperative
commands which stay in their process group. The timeout bounds the stage
command. Git preflight calls have independent timeouts. Run the synthetic
suite with python3 scripts/test_qualify.py.
