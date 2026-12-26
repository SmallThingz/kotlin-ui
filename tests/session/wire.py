"""Check one drag in two WAYLAND_DEBUG=client logs, alongside probe payload checks."""
import re

# libwayland uses @ or # depending on version. IDs are local to each client.
_EVENT = re.compile(r"(wl_data_(?:source|device|offer|device_manager))[@#](\d+)\.(\w+)\((.*)\)\s*$")


def _events(text):
    return [m.groups() for line in text.splitlines() if (m := _EVENT.search(line))]


def _one(values, what):
    if len(values) != 1:
        raise ValueError(f"expected one {what}, found {len(values)}")
    return values[0]


def _object(args, interface):
    return _one(re.findall(rf"\b{interface}[@#](\d+)\b", args), interface)


def _mimes(events, method):
    return {m[1] for _, _, op, args in events
            if op == method and (m := re.search(r'"([^"]+)"', args))}


def _check(ok, what):
    if not ok:
        raise ValueError(f"invalid Wayland drag: {what}")


def verify(source_text, target_text):
    """Return wire evidence for the fixture's single drag, or raise ValueError."""
    src, dst = _events(source_text), _events(target_text)
    start = _one([i for i, (_, _, op, _) in enumerate(src) if op == "start_drag"], "start_drag")
    source = _object(src[start][3], "wl_data_source")
    drop = _one([i for i, (_, _, op, _) in enumerate(dst) if op == "drop"], "drop")
    device = dst[drop][1]
    enters = [i for i, (kind, oid, op, _) in enumerate(dst[:drop])
              if (kind, oid) == ("wl_data_device", device) and op in ("enter", "leave")]
    _check(enters and dst[enters[-1]][2] == "enter", "drop without enter")
    enter = enters[-1]
    offer = _object(dst[enter][3], "wl_data_offer")

    # Bound each lifetime to exclude earlier clipboard objects with recycled IDs.
    def lifetime(log, at, create, kind, oid, owner=None):
        births = [i for i, (_, obj, op, args) in enumerate(log[:at])
                  if op == create and (owner is None or obj == owner)
                  and _object(args, kind) == oid]
        _check(births, f"missing {create}")
        events = []
        for i in range(births[-1] + 1, len(log)):
            if log[i][:2] != (kind, oid):
                continue
            if log[i][2] == "destroy":
                _check(i > at, f"stale {kind}")
                break
            events.append((i, *log[i][1:]))
        return events

    sends = lifetime(src, start, "create_data_source", "wl_data_source", source)
    receives = lifetime(dst, enter, "data_offer", "wl_data_offer", offer, device)
    performed = _one([i for i, _, op, _ in sends if op == "dnd_drop_performed"], "dnd_drop_performed")
    finished = _one([i for i, _, op, _ in sends if op == "dnd_finished"], "dnd_finished")
    finish = _one([i for i, _, op, _ in receives if op == "finish"], "finish")
    _check(start < performed < finished and enter < drop < finish, "event order")
    _check(all(op != "cancelled" for _, _, op, _ in sends), "cancelled source")
    advertised = _mimes([e for e in sends if e[0] < start], "offer")
    offered = _mimes([e for e in receives if e[0] < enter], "offer")
    target = [e for e in receives if enter < e[0] < finish]
    accepted = _mimes(target, "accept")
    sent = _mimes([e for e in sends if start < e[0] < finished], "send")
    received = _mimes(target, "receive")
    _check(accepted and accepted <= offered <= advertised, "offer or accept MIME")
    _check(sent and sent == received and sent <= accepted, "send/receive MIME")
    return dict(source_id=int(source), offer_id=int(offer), destination_device=int(device),
                accepted_mime=sorted(accepted), transferred_mime=sorted(sent),
                drop_performed=True, finish=True, dnd_finished=True)
