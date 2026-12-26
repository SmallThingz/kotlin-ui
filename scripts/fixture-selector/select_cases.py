"""Offline manifest selector. Never opens touched paths or executes selectors."""
import argparse
import json
import os
import re
import stat
from pathlib import Path

LIMIT = 262144
NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")
PART = re.compile(r"[A-Za-z0-9_.+-]+")


def require(ok, msg):
    if not ok:
        raise ValueError(msg)


def unique_object(pairs):
    obj = dict(pairs)
    require(len(obj) == len(pairs), "duplicate JSON key")
    return obj


def load(path):
    fd = os.open(path, os.O_RDONLY | os.O_NONBLOCK | os.O_NOFOLLOW)
    with os.fdopen(fd, "rb") as f:
        require(stat.S_ISREG(os.fstat(fd).st_mode), "regular manifest required")
        raw = f.read(LIMIT + 1)
    require(len(raw) <= LIMIT, "manifest exceeds 256 KiB")
    return json.loads(raw.decode("utf-8"), object_pairs_hook=unique_object)


def valid_path(item, boundary=False):
    require(type(item) is str and len(item) <= 512, "invalid path")
    repo, _, path = item.partition(":")
    if boundary and path.endswith("/"):
        path = path[:-1]
    require(NAME.fullmatch(repo) and all(PART.fullmatch(p) and p not in (".", "..")
                                        for p in path.split("/")), "expected repo:relative/path")
    return repo


def strings(values):
    require(type(values) is list and 0 < len(values) <= 256 and
            all(type(v) is str for v in values) and len(set(values)) == len(values),
            "expected 1-256 distinct strings")
    return sorted(values)


def inventory(data):
    require(type(data) is dict and set(data) == {"version", "repos", "cases"}
            and type(data["version"]) is int and data["version"] == 1, "bad manifest schema")
    repos = data["repos"]
    require(type(repos) is dict and 0 < len(repos) <= 64, "bad repositories")
    for name, revision in repos.items():
        require(NAME.fullmatch(name) and type(revision) is str and
                re.fullmatch("[a-f0-9]{40}|[a-f0-9]{64}", revision), "expected pinned revision")
    cases = data["cases"]
    require(type(cases) is dict and 0 < len(cases) <= 512, "bad cases")
    for key, case in cases.items():
        owner, _, name = key.partition(":")
        require(owner in repos and NAME.fullmatch(name), "invalid case id")
        require(type(case) is dict and set(case) == {"selector", "boundary"}, "bad case schema")
        selector = case["selector"]
        require(valid_path(selector) == owner, "selector belongs to different repository")
        paths = strings(case["boundary"])
        require(selector in paths, "boundary must include exact fixture file")
        for p in paths:
            require(valid_path(p, True) in repos, "unknown dependency repository")
    return cases


def plan(data, *, exact=None, touched=None, listing=False):
    cases = inventory(data)
    require(sum((exact is not None, touched is not None, listing)) == 1, "one mode required")
    if exact is not None:
        keys = strings(exact)
        require(set(keys) <= cases.keys(), "unknown case")
    else:
        keys = sorted(cases)
    hits = {key: [] for key in keys}
    unknown = []
    if touched is not None:
        for item in strings(touched):
            valid_path(item)
            found = False
            for key in keys:
                if any(item.startswith(p) if p.endswith("/") else item == p
                       for p in cases[key]["boundary"]):
                    hits[key].append(item)
                    found = True
            if not found:
                unknown.append(item)
    rows = []
    for key in keys:
        if touched is None or hits[key] or unknown:
            row = dict(id=key, selector=cases[key]["selector"], matched=hits[key])
            if listing:
                row["boundary"] = sorted(cases[key]["boundary"])
            rows.append(row)
    return dict(version=1, mode="inventory" if listing else "exact" if exact else "touched",
                repos=data["repos"], review_unmapped=unknown, selected=rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("manifest", type=Path)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--list", action="store_true")
    modes.add_argument("--case", action="append")
    modes.add_argument("--touched", action="append")
    args = parser.parse_args()
    try:
        result = plan(load(args.manifest), exact=args.case, touched=args.touched, listing=args.list)
    except (ValueError, OSError, RecursionError) as error:
        parser.error(str(error))
    print(json.dumps(result, sort_keys=True, indent=2))


if __name__ == "__main__":
    main()
