"""Planner checks only. No application or fixture imports."""
from pathlib import Path
import tempfile
import unittest
from select_cases import LIMIT, load, plan

PUBLIC = Path(__file__).parent/"examples/public.json"


def ids(result):
    return [row["id"] for row in result["selected"]]


class Tiny(unittest.TestCase):
    def setUp(self):
        self.data = dict(version=1, repos={"a": "1"*40, "b": "2"*40}, cases={
            "a:unit": dict(selector="a:test.py", boundary=["a:test.py", "a:src/", "a:common.h"]),
            "b:unit": dict(selector="b:test.py", boundary=["b:test.py", "a:common.h"])})

    def test_cross_repository(self):
        self.assertEqual(ids(plan(self.data, touched=["a:common.h"])), ["a:unit", "b:unit"])

    def test_namespaced(self):
        self.assertEqual(ids(plan(self.data, touched=["a:test.py"])), ["a:unit"])
        self.assertEqual(ids(plan(self.data, exact=["b:unit"])), ["b:unit"])

    def test_directory_separator(self):
        self.assertEqual(ids(plan(self.data, touched=["a:src/main.cc"])), ["a:unit"])
        self.assertEqual(plan(self.data, touched=["a:src2/main.cc"])["review_unmapped"],
                         ["a:src2/main.cc"])

    def test_unknown_combined(self):
        for path in ["b:unknown", "new:src/main.py"]:
            result = plan(self.data, touched=["a:test.py", path])
            self.assertEqual(result["review_unmapped"], [path])
            self.assertEqual(ids(result), ["a:unit", "b:unit"])

    def test_stable(self):
        paths = ["a:common.h", "b:test.py"]
        self.assertEqual(plan(self.data, touched=paths), plan(self.data, touched=paths[::-1]))

    def test_invalid_modes(self):
        for kwargs in ({}, dict(exact=[]), dict(exact=["a:*"]), dict(touched=[]),
                       dict(exact=["a:unit"]*2), dict(listing=True, touched=["a:test.py"])):
            with self.assertRaises(ValueError):
                plan(self.data, **kwargs)

    def test_bad_paths(self):
        for path in ["a:../x", "a:/tmp", "a:x/./y", "a:x/", "a:x//y", "a:x;sh", "a:x\ny", "x"]:
            with self.assertRaises(ValueError):
                plan(self.data, touched=[path])

    def test_invalid_manifest(self):
        for bad in [dict(boundary=[]), dict(boundary=["a:src/"]), dict(selector="b:test.py"),
                    dict(boundary=["a:test.py", "missing:shared"]), dict(command="ignored")]:
            case = self.data["cases"]["a:unit"]
            with self.assertRaises(ValueError):
                plan(dict(self.data, cases={"a:unit": dict(case, **bad)}), listing=True)

    def test_file_limits(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root)/"manifest"
            for raw in (b'{"a":1,"a":2}', b" "*LIMIT+b"1"):
                path.write_bytes(raw)
                with self.assertRaises(ValueError):
                    load(path)
            alias = Path(root)/"alias"
            alias.symlink_to(path)
            with self.assertRaises(OSError):
                load(alias)


class PublicInventory(unittest.TestCase):
    def test_myfm(self):
        data = load(PUBLIC)
        self.assertEqual(ids(plan(data, touched=["myfm:tests/ui_sidebar_resize.py"])),
                         ["myfm:sidebar-resize"])
        self.assertEqual(ids(plan(data, touched=["myfm:build/myfm"])),
                         ["myfm:sidebar-narrow", "myfm:sidebar-resize"])

    def test_myted(self):
        data = load(PUBLIC)
        self.assertEqual(ids(plan(data, touched=["myted:src/history_codec.rs"])),
                         ["myted:history-alloc"])
        self.assertEqual(ids(plan(data, touched=["myted:packaging/myted.desktop"])),
                         ["myted:launcher-alias"])

    def test_public_scope(self):
        data = load(PUBLIC)
        self.assertEqual(len(ids(plan(data, touched=["myfm:Cargo.toml"]))), 4)
        self.assertEqual(ids(plan(data, touched=["myfm:tests/ui_sidebar_narrow.py",
                                                 "myted:tests/launcher_alias.sh"])),
                         ["myfm:sidebar-narrow", "myted:launcher-alias"])
