#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
# Copyright (c) 2026 ItsMeSamey
import copy
import importlib.util
import json
import pathlib
import unittest

spec = importlib.util.spec_from_file_location('export_mywm_native', pathlib.Path(__file__).with_name('export_mywm_native.py'))
module = importlib.util.module_from_spec(spec); spec.loader.exec_module(module)


class Geometry(unittest.TestCase):
    def setUp(self):
        self.raw = module.DATA.read_bytes()
        self.data = module.parse(self.raw)

    def test_existing_geometry_and_deterministic_export(self):
        d = self.data
        self.assertEqual(d['height'], 390)
        self.assertEqual(d['linear_rows'], {'top':44,'pitch':38})
        self.assertEqual(d['tile_rows'], {'top':166,'pitch':51,'left':12,'horizontal_pitch':191})
        self.assertEqual(d['audio_buttons'], {'speaker_x':12,'microphone_x':48,'width':34,'top_offset':4,'height':30})
        self.assertEqual(d['sliders']['normal'], {'x':52,'width':174,'hit_left':6,'hit_right':6})
        self.assertEqual(d['sliders']['volume'], {'x':90,'width':136,'hit_left':4,'hit_right':6})
        self.assertEqual(module.export(self.raw), module.export(self.raw))
        self.assertIn('CROSS_PATHS: &[&[(i8, i8)]] = &[&[(4, 4), (16, 16)], &[(4, 16), (16, 4)]]', module.export(self.raw))

    def test_invalid_overlap_and_schema(self):
        for transform in (lambda d: d['audio_buttons'].update(microphone_x=20),
                          lambda d: d['sliders']['volume'].update(x=80),
                          lambda d: d['sliders']['normal'].update(width=0),
                          lambda d: d['audio_buttons'].update(height=True),
                          lambda d: d['cross_strokes'][0][0].__setitem__(0,21),
                          lambda d: d.update(schema='future')):
            d=copy.deepcopy(self.data);transform(d)
            with self.assertRaises(ValueError):module.parse(json.dumps(d).encode())
        with self.assertRaises(ValueError): module.parse(b'{"height":1,"height":2}')


if __name__ == '__main__': unittest.main()
