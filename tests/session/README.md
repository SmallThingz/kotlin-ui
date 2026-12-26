# Replay recorded WM55 evidence

Use Python 3.11+ from the repository root. Before extraction, verify that
`wm55-session.zip` has SHA-256
`53a116faac1dfb44e90f6d9cd8dd979fe18219463ed595dde94da32af4aa7808`.
Set `absolute_dir` to the extracted `evidence` directory or the approved
original passing attempt containing `receipt.json` and `artifacts/`.
Keep those regular files immutable. Resolve reused results to their
approved origin first.

```sh
store=$(mktemp -d)
python3 -B scripts/qualify.py tests/session/wm55.json "$store" \
  --policy tests/session/wm55-policy.json --evidence "$absolute_dir" --preview
```

Remove `--preview` to run the offline checks. The policy independently pins
the original receipt, assertion file, verifier and wire parser by SHA-256.
Never regenerate trusted pins from the evidence being checked. Missing
inputs, mismatches or timeouts fail closed. No compositor starts and
there is no live fallback.

A pass confirms recorded focus, resize, pixel, drag and resource assertions
only. The original cloud capture had `sandbox=false`. Its commit identifies
a synthetic test snapshot. Package and executable hashes identify WM55.
Resource ceilings are illustrative and the recording samples two endpoints.

### Reuse a build for another app check

Keep the original build receipt and raw artifacts together. The runner
never executes binaries in that directory. Choose the smallest useful
subset of the assertions. For example, save the following as focus.json
to check the target client's single evdev key press and release.

```json
{"version":1,"focus":{"target":30}}
```

Review the bytes and replace only the spec digest in a private copy of the
policy. For a new capture, independently approve its receipt as well.
Use the same store with the new spec and policy. The two clients must
provide standard libwayland traces for the requested roles. See wm55.json
for the complete example. Per-app payload checks stay with the producer.

The runner checks the pinned receipt and all artifacts on every call.
A miss runs only the verifier with a ten-second deadline. A pass writes
a JSON report to raw.log alongside receipt.json. On reuse follow origin
to the passing receipt. The preview checks pins and files without running
assertions. Replay cannot authorize live fixture mounts or an Android build.

Run the integration tests with
`python3 -B scripts/test_replay.py "$absolute_dir"`.
