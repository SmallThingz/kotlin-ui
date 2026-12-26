"""Offline regression cases. Pass the evidence directory from wm55-session.zip."""
import json
from pathlib import Path
import shutil
import sys
import tempfile

from spec import digest, run

PIN = "7bd9bb4d3e695dd49a68e0e05293819da705f67e07053a9378d433c76694d68d"
original = Path(sys.argv[1])
example = Path(__file__).with_name("wm55.json")
baseline = run(example, original, PIN)
if baseline["status"] != "pass":
    sys.exit(str(baseline))
with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    spec = root/"case.json"
    def case(name, expected, data, pin=PIN):
        spec.write_text(data if isinstance(data, str) else json.dumps(data))
        r = run(spec, root, pin)
        if r["stage"] != expected or (r["status"] == "pass") != (expected == "complete"):
            raise RuntimeError((name, r))
        print(json.dumps(dict(case=name, observed=expected, status="pass")))

    receipt = root/"receipt.json"
    shutil.copyfile(original/"receipt.json", receipt)
    shutil.copytree(original/"artifacts", root/"artifacts")
    full = json.loads(example.read_text())
    if run(example, root, PIN) != baseline:
        raise RuntimeError("path-dependent output")
    case("single-role", "complete", dict(version=1, focus={"target": 30}))
    case("wrong-pin", "provenance", full, "0"*64)
    case("no-command", "spec", dict(full, argv=["true"]))
    case("empty", "spec", dict(version=1))
    case("duplicate", "spec", '{"version":1,"version":1,"focus":{"source":30}}')
    case("bool", "spec", dict(full, focus={"source": True}))
    case("nonfinite", "spec", dict(full, resources={"source": {"rss_kib": float("nan")}}))
    case("wrong-key", "focus", dict(full, focus={"source": 31}))
    case("wrong-size", "resize", dict(full, resize={"target": [541, 680]}))
    case("wrong-position", "pixel", dict(full, pixel=[811, 340, "27a675"]))
    case("wrong-action", "drag", dict(full, drag=dict(full["drag"], action=2)))
    case("budget", "resources", dict(full, resources={"compositor": {"cpu_pct": 1}}))

    # Re-pin only temporary synthetic variants to exercise checks after hashing.
    for name, stage, file, old, new in [
        ("focus-lost", "focus", "logs/source.trace", b"wl_keyboard#21.enter", b"ignored"),
        ("no-ack", "resize", "logs/target.trace", b".ack_configure(", b".ignored("),
        ("wrong-rgb", "pixel", "logs/destination.rgb", bytes.fromhex("27a675"), b"abc"),
        ("wrong-press", "drag", "logs/source.trace", b".button(41,", b".button(42,"),
        ("no-finish", "drag", "logs/target.trace", b".finish()", b".ignored()"),
        ("bad-interval", "resources", "stages.jsonl", b'"cpu_pct": 89.55', b'"cpu_pct": 0')]:
        path = root/"artifacts"/file
        raw = path.read_bytes()
        changed = raw.replace(old, new)
        path.write_bytes(changed)
        case(name+"-tamper", "provenance", full)
        r = json.loads(receipt.read_bytes())
        r["artifacts"][file] = dict(sha256=digest(changed), size=len(changed))
        receipt.write_text(json.dumps(r))
        case(name, stage, full, digest(receipt.read_bytes()))
        path.write_bytes(raw)
        shutil.copyfile(original/"receipt.json", receipt)
