# Fresh key DOWN ownership regression

Run the production click controller against JVM fixtures with a local JDK 17 or newer and `kotlinc` on PATH. The fixtures exercise key ownership, repeat handling, focus loss, cancellation, and detach/rebind.

From within the library Git checkout, run:

```sh
(
  set -eu
  repo_root="$(git rev-parse --show-toplevel)"
  fixture_dir="$repo_root/tests/host-fixtures/keys"
  controller_rel='src/main/kotlin/smallthingz/ui/interaction/view/ViewClickController.kt'
  run_dir="$(mktemp -d "${TMPDIR:-/tmp}/fresh-keydown.XXXXXXXX")"
  trap 'rm -rf -- "$run_dir"' EXIT

  kotlinc -jvm-target 17 -include-runtime \
    "$repo_root/$controller_rel" \
    "$fixture_dir/Os.kt" "$fixture_dir/View.kt" "$fixture_dir/RepeatControls.kt" \
    -d "$run_dir/candidate.jar"
  java -cp "$run_dir/candidate.jar" RepeatControlsKt
)
```

The fixed controller should exit 0 and report:

```text
RESULT cases=41 failures=0; real-controller/JVM-fixtures, not Android runtime
```
