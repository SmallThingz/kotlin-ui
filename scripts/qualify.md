# Developer workflow

For post-build checks over retained native traces, use the [offline replay](../tests/session/README.md). It needs no build or display.

## Reviewed CI and local runs

Use Python 3.11+, Git and Linux. Run from a clean, fully available checkout.
Keep the runner and policy trusted and independent of proposed changes.
Use a private store and trusted, credential-free toolchain with stable inputs.
Never run an unreviewed fork's runner or Gradle configuration on a host.

Try a full synthetic run from a checkout containing the examples. This
self-pinned policy is for the demonstration only. It allows no Git changes.
The explicit `--hello` option runs only the byte-pinned Python example
locally. It cannot run custom commands or fixtures.

```sh
store=$(mktemp -d)
plan=scripts/examples/hello.json
python3 -B - "$plan" > "$store/policy.json" <<'PY'
import hashlib, json, pathlib, subprocess, sys
def rev(ref):
    return subprocess.check_output(['git', 'rev-parse', ref]).decode().strip()
data = pathlib.Path(sys.argv[1]).read_bytes()
print(json.dumps(dict(base=rev('HEAD'), commit=rev('HEAD'), tree=rev('HEAD^{tree}'),
    allowed=[], full=True, guard=True, disk=1048576, memory=67108864, seconds=20,
    environment='demo-v1', plan=dict(size=len(data),sha256=hashlib.sha256(data).hexdigest()))))
PY
python3 -B scripts/qualify.py "$plan" "$store" --policy "$store/policy.json" --hello
python3 -B scripts/qualify.py "$plan" "$store" --policy "$store/policy.json" --hello
```

For CI, supply independently approved full base and candidate commit IDs,
candidate tree, exactly changed paths (both names on rename), plan byte
size and SHA-256, toolchain identity in environment, positive free bytes
for disk and memory, timeout per command, and the upstream guard result.
Use full=false only against a previously qualified base with unchanged
external inputs and environment. Otherwise use full=true. Keep external
plans and controls immutable. Use a new environment ID on tool changes.

```sh
python3 -B scripts/qualify.py "$plan" "$store" --policy "$policy" --preview &&
python3 -B scripts/qualify.py "$plan" "$store" --policy "$policy"
```

See [example plans](examples/README.md). A tracked plan, runner, staged path
or input change selects the pair. The commands share one work tree, target
and private home. Each gets an empty out directory. A failure stops the pair.
Declare every output file. Only a complete passing pair can be reused after
rechecking inputs, raw log and artifact hashes. Follow origin on reuse.
Inspect status and exit code together. Skipped and planned never certify
a build. Keep the store intact. No automatic cleanup runs.

To reuse a producer output across plans, declare its approved size and
SHA-256 under the consumer plan's inputs (for example, the key app).
In the consumer policy add the following field, using the full key from
the passing producer receipt in this same store.

```json
"consumers": {"app": {"key": "<64 lowercase hex digits>", "artifact": "release/hello.pyz"}}
```

The consumer reads inputs/app. The first valid receipt in sorted path
order supplies the bytes. Both stages, every output and the raw log must
still verify. The receipt records the producer path. A missing or changed
producer fails closed without rebuilding or reading a checkout substitute.
Use full=true when a producer reference changes independently of Git.

Native commands require Bubblewrap with working namespaces. No host fallback.
Add identical ordered mounts to the plan and independent policy for typed
read-only fixtures under /work/fixtures. Source paths refer to hashed inputs.
For package metadata put the previous metadata and exact transition in
policy and candidate metadata in plan. See [guard formats](qualify_guard.md).
Use the same private filesystem for store and build space. Minima are
sampled before staging and each command. They are not quotas.

The Kotlin plan uses the trusted offline host runner directly. Set
GRADLE_USER_HOME to a private absolute directory on the same filesystem
and warm it first. Host status and XML paths appear in raw.log. Gradle
manages its own incremental outputs. No product release runs in that mode.

## Host setup and pin review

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
