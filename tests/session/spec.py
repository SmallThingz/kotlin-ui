"""Offline assertions over an independently pinned native qualification receipt."""
import hashlib
import json
import math
from pathlib import Path
import re
import sys

from wire import verify

ROLES = ("source", "target")
LIMITS = {"cpu_pct", "rss_kib", "pss_kib", "sampled_peak_rss_kib", "sampled_peak_pss_kib"}
def digest(data):
    return hashlib.sha256(data).hexdigest()


def check(value, message):
    if not value:
        raise ValueError(message)


def decode(data):
    def unique(items):
        check(len(dict(items)) == len(items), "duplicate key")
        return dict(items)
    def finite(token):
        value = float(token)
        check(math.isfinite(value), "nonfinite number")
        return value
    return json.loads(data, object_pairs_hook=unique, parse_float=finite,
                      parse_constant=lambda _: check(False, "nonfinite number"))


def read(path, limit=4194304):
    check(path.resolve() == path.absolute() and path.is_file(), "expected regular file")
    with path.open("rb") as stream:
        data = stream.read(limit + 1)
    check(len(data) <= limit, "input exceeds size limit")
    return data


def number(n, low=0, high=65535):
    return type(n) is int and low <= n <= high


def validate(spec):
    keys = {"focus", "resize", "pixel", "drag", "resources"}
    check(type(spec) is dict and number(spec.get("version"), 1, 1)
          and set(spec) <= keys | {"version"} and set(spec) & keys, "schema")
    for key in ("focus", "resize", "resources"):
        if key in spec:
            allowed = (*ROLES, "compositor") if key == "resources" else ROLES
            check(type(spec[key]) is dict and spec[key] and set(spec[key]) <= set(allowed), key)
    for key in spec.get("focus", {}).values():
        check(number(key, 1, 767), "key")
    for size in spec.get("resize", {}).values():
        check(type(size) is list and len(size) == 2 and all(number(n, 1) for n in size), "size")
    if "pixel" in spec:
        p = spec["pixel"]
        check(type(p) is list and len(p) == 3 and number(p[0]) and number(p[1])
              and isinstance(p[2], str) and re.fullmatch("[0-9a-f]{6}", p[2]), "pixel")
    if "drag" in spec:
        d = spec["drag"]
        check(type(d) is dict and set(d) == {"button", "action", "mime"}
              and number(d["button"], 1, 767) and number(d["action"], 1, 2)
              and isinstance(d["mime"], str) and re.fullmatch(r"[!-~]{1,128}", d["mime"]), "drag")
    for limits in spec.get("resources", {}).values():
        check(type(limits) is dict and limits and set(limits) <= LIMITS
              and all(type(n) in (int, float) and 0 <= n <= 1e12 for n in limits.values()), "limits")


def one(items, label):
    check(len(items) == 1, label)
    return items[0]


def surface(text):
    xd, wl = one(re.findall(r"get_xdg_surface\(new id xdg_surface#(\d+), wl_surface#(\d+)\)", text),
                 "one xdg surface required")
    top = one(re.findall(rf"xdg_surface#{xd}\.get_toplevel\(new id xdg_toplevel#(\d+)\)", text),
              "one toplevel required")
    return wl, xd, top


def focus(text, key):
    wl, _, _ = surface(text)
    active, events = {}, []
    for seat, op, args in re.findall(r"wl_keyboard#(\d+)\.(enter|leave|key)\(([^)]*)\)", text):
        fields = args.split(", ")
        if op == "key" and int(fields[2]) == key:
            check(active.get(seat) == "wl_surface#"+wl, "key without focus")
            events.append((seat, fields[3]))
        elif op == "enter":
            active[seat] = fields[1]
        elif op == "leave":
            active.pop(seat, None)
    check(len(events) == 2 and events == [(events[0][0], "1"), (events[0][0], "0")], "key pair")
    return key


def resize(text, size):
    wl, xd, top = surface(text)
    previous = pending = serial = ack = configured = None
    for obj, op, args in re.findall(r"(\w+#\d+)\.(configure|ack_configure|commit)\(([^)]*)\)", text):
        if obj == "xdg_toplevel#"+top:
            pending = list(map(int, args.split(", ")[:2]))
        elif obj == "xdg_surface#"+xd and op == "configure":
            serial, configured, pending, ack = args, pending, None, None
        elif obj == "xdg_surface#"+xd and op == "ack_configure" and args == serial:
            ack, serial = configured, None
        elif obj == "wl_surface#"+wl and op == "commit" and ack:
            if previous and previous != size and ack == size:
                return size
            previous, ack = ack, None
    raise ValueError("missing committed size change")


def drag(src, dst, d):
    proof = verify(src, dst)
    check(proof["transferred_mime"] == [d["mime"]], "drag MIME")
    serial = one(re.findall(rf"wl_data_device#\d+\.start_drag\(wl_data_source#\d+, wl_surface#{surface(src)[0]}, [^,]+, (\d+)\)", src), "drag origin")
    check(re.search(rf"wl_pointer#\d+\.button\({serial}, \d+, {d['button']}, 1\)", src.split(".start_drag(")[0]), "drag press")
    check(re.search(rf"wl_data_device#{proof['destination_device']}\.enter\(\d+, wl_surface#{surface(dst)[0]}, [^)]*wl_data_offer#{proof['offer_id']}\)", dst), "destination")
    for text, obj, oid in ((src, "source", proof["source_id"]), (dst, "offer", proof["offer_id"])):
        actions = re.findall(rf"wl_data_{obj}#{oid}\.action\((\d+)\)", text)
        check(actions and int(actions[-1]) == d["action"], "drag action")
    return dict(proof, press_serial=int(serial), action=d["action"])


def evaluate(spec, files, result):
    rows = [decode(line) for line in files["stages.jsonl"].splitlines()]
    check(all(row["status"] == "pass" for row in rows) and rows[-1]["stage"] == "complete",
          "incomplete native run")
    def stage(name):
        return one([r for r in rows if r["stage"] == name], name)
    result["baseline_sandbox"] = stage("mode")["sandbox"]
    check(stage("mode")["backend"] == "mywm" and stage("nested")["display"]
          and stage("complete") == rows[-1], "native session")
    def trace(role):
        return files["logs/"+role+".trace"].decode().replace("@", "#")
    for name, operation in (("focus", focus), ("resize", resize)):
        if name in spec:
            result["stage"] = name
            result[name] = {r: operation(trace(r), v) for r, v in sorted(spec[name].items())}
    if "pixel" in spec:
        result["stage"] = "pixel"
        row = stage("readback")
        check([row["x"], row["y"], row["rgb"]] == spec["pixel"]
              and files["logs/destination.rgb"].hex() == row["rgb"], "pixel mismatch")
        result["pixel"] = spec["pixel"]
    if "drag" in spec:
        result["stage"] = "drag"
        result["drag"] = drag(trace("source"), trace("target"), spec["drag"])
    if "resources" in spec:
        result["stage"] = "resources"
        result["resources"] = {}
        for role, limits in sorted(spec["resources"].items()):
            row = one([r for r in rows if r["stage"] == "metrics" and r["process"] == role], role)
            seconds = (row["monotonic_ns"] - row["before_ns"]) / 1e9
            check(seconds > 0 and seconds == row["seconds"] and row["ticks_per_second"] > 0
                  and row["cpu_pct"] == round(100*row["cpu_delta_ticks"]/row["ticks_per_second"]/seconds, 2),
                  "metric interval")
            for key, limit in sorted(limits.items()):
                value = row[key]
                check(type(value) in (int, float) and math.isfinite(value) and 0 <= value <= limit,
                      role+"."+key)
            result["resources"][role] = dict(seconds=seconds, **{k: row[k] for k in limits})


def run(spec_path, root, pin):
    result = dict(kind="native-replay", status="fail", stage="spec")
    try:
        raw = read(Path(spec_path), 16384)
        result["spec_sha256"] = digest(raw)
        spec = decode(raw)
        validate(spec)
        result["stage"] = "provenance"
        root = Path(root).absolute()
        raw = read(root/"receipt.json", 262144)
        check(digest(raw) == pin, "receipt digest")
        receipt = decode(raw)
        check(receipt["status"] == "passed" and receipt["exit"] == 0, "origin required")
        files = {}
        check(len(receipt["artifacts"]) <= 32 and
              sorted(receipt["artifacts"]) == sorted(receipt["plan"]["outputs"]), "artifact set")
        for name, stamp in receipt["artifacts"].items():
            check(re.fullmatch(r"(logs/)?[a-zA-Z0-9_][a-zA-Z0-9_.-]*", name), "artifact name")
            data = read(root/"artifacts"/name)
            check(stamp == dict(size=len(data), sha256=digest(data)), "artifact digest")
            files[name] = data
        runtime = decode(files["runtime.json"])
        check(re.fullmatch("[a-f0-9]{64}", runtime["payload/wm"]["sha256"]), "WM identity")
        result.update(receipt_sha256=pin, key=receipt["key"], commit=receipt["plan"]["commit"],
                      inputs=receipt["plan"]["inputs"], runtime=runtime)
        evaluate(spec, files, result)
        result.update(status="pass", stage="complete")
    except (ValueError, TypeError, KeyError, IndexError, ArithmeticError, OSError, RecursionError) as exc:
        result["error"] = str(exc)[:120] if type(exc) is ValueError else type(exc).__name__
    return result


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit("usage: spec.py SPEC EVIDENCE_DIR RECEIPT_SHA256")
    outcome = run(*sys.argv[1:])
    print(json.dumps(outcome, sort_keys=True, allow_nan=False))
    sys.exit(int(outcome["status"] != "pass"))
