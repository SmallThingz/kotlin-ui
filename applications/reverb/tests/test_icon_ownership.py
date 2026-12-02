"""Source-only icon ownership and byte-identical geometry relocation checks."""
import hashlib
from pathlib import Path
import re
import unittest

APP_ROOT = Path(__file__).resolve().parents[1]
ROOT = APP_ROOT.parent.parent
PROVENANCE = APP_ROOT / 'docs/provenance'
SHARED_ICONS = ROOT / 'src/main/kotlin/smallthingz/ui/icons'
REVERB_ICONS = APP_ROOT / 'src/main/kotlin/smallthingz/ui/reverb/ReverbIconPaths.kt'

# Fixed SHA-256 baselines from the original icon relocation and visibility extension.
PATH_HASHES = {
    "addPath0": "f39243baa7e1043cceb25170b76c235bdf6bf0b3b63f9e480802b11e4ff95f03",
    "arrowDropDownPath0": "42e99ade33f10e0208d929899d1c4e38923cd6d746ffa6cfd1f8721627741545",
    "audioFilePath0": "a77373eaa67e62d516b6be4de687b0b7011fb1a72fe9a9add61507b61b62fc25",
    "backPath0": "6f361b05556d219704812f3746cc96bcc4742240dc05dcc7c47776f665fa0fc5",
    "backgroundWarningPath0": "b8d0df8a382597fe700c550c1b292d5a546155a75b9cddb519814b5904af5a24",
    "browserPath": "45b13e2cc30bbf5d70f1c3ca435c06258dc3568cf78d05c9bc902a434dd5fbf0",
    "capturePath0": "66e09f69879d1ac1017864b19ce8af236f10996029ed411c1731e8be60e11052",
    "checkPath0": "b3c7cdc2e2ff920f7ab489096a95d8265c8b55b56a61da8c8d3cb0a1296d37b2",
    "checkedPath0": "df7850dd450d7e46ee8bf032968a92c1b6ece2b8d5efa90dc60a22d5490d8668",
    "closePath0": "86bd88d1eee7a5632b61d6115ed749c01a896aa2cab1231de34c7cb66a5ff017",
    "copyPath0": "570c26f3fdacc334b9d279f03bbfc6b00b458c4a549082178d3c4afc0f594403",
    "deletePath0": "285dee6e645c27463a7c75b2f2dc80d19808d432afd711cc75163a045aaad7a7",
    "editPath0": "0cf23501ce29cff88ba73df396d24cb69e0aba989acfc580611d67061249efb4",
    "exportRangePath0": "4ed2ed9133be0f2c29735eb42053b008fc9b71fa974b26472c5f31985002092c",
    "folderPath0": "43853207e4ff16528b884771122faa0f5a89dd9e3a41a5edd4c9fecf6c4684c0",
    "githubPath": "097541dfd01b574dc360724638c581923daa8694957bfcd47011fec4ac38ab2b",
    "incidentsPath0": "7e504f262feafc7b03cc8a88e3a619f3579497535d61462d33bc084a8b9622b1",
    "infoPath0": "e0b469b0197c3d6b757212aef4ed86b796f708215dd56d0c4fd9be069ddebbfe",
    "libraryPath0": "20301b4e7d349fb7dd442436a32020ac09422a62a01177d130b9da3f483ef0e7",
    "loopingPath0": "039f2317effcd660873a73e0f99eddb53f71d83262b268a1be72600d1112764f",
    "multiSelectPath0": "056b0dc68ad55ef4ab2b2a118a18068b0bbd395541f7e246670bab0615e1ae66",
    "oneShotPath0": "364874c0dbdcc2c95bde5583bb33841e4934633b56aaa2b240f882444e51d136",
    "pausePath0": "d6ebb0cbaeacc30e52ca63d9c0ea52a81121b377b7db19e66f8ab0adabc4e75f",
    "playPath0": "eda28d8a51051a632882eca68039b3154046491c75956677d1e49b6a6e7502fb",
    "resetPath0": "8152c84717a84523bb8e1a55d58b5c63d749a661991d62179d231673008b5f57",
    "resetPath1": "6a7ad20ba06f9cdf152c2449d33a4f2509b4b175f5c615722b5aac9a67c1d057",
    "savePath0": "0170e0748cdb95fa80e55a44ebf7c755811f8691dd288510a2a6c76c568081d5",
    "settingsPath0": "6a186cde25543f25747c52e36e41bc759b1a9c7075b1bdf1546addff75c0aefb",
    "sharePath0": "4f5716610fd8c11e765a1b3320aa595eccbb81dec064a1e54d46529b651861ce",
    "themeDarkPath0": "524177d9596a4918090bdc4f21cb2890f0d354489c3807fa9f7c2595865a2578",
    "themeLightPath0": "0bdfda30dac3fdca74131755ac7e806353a48efc251b1d9c2d095f3212904b1e",
    "themeSystemPath0": "8d7ae733e27e1591ad5e7af7e2933d637eba245717732923a293bbe0e3dfdd3b",
    "trimPath0": "10014cfee33ee1bb020b26362ddb3dd036785e74e30895ffaf4c7927318aa1c8",
    "uncheckedPath0": "4722e55588fed9bec110646ba0cb254cb7a48796808044475856050671f6f421",
    "undoPath0": "06e5a43973c6986249106acfd466242afefa911eb16bbd72939df6ed41433d6d",
    "visibilityOffPath": "a7dc8c16c63db73e962b1a3dcb64e020b5a859e9dadcd548151f337d58fe3fe2",
    "visibilityPath": "ad3ef4573fb4aaf3205dcf64969618a1e66ce714dcbf1ae33987d6ade046de17"
}
BROWSER_PATH_SHA256 = '54805d6fd3c755411a86de741aee88a24cf5e7bad46fc39b99ee7b43a4e3c79f'


class IconOwnershipTest(unittest.TestCase):
    def test_relocated_path_commands_retain_recorded_geometry(self):
        found = {}
        for source in (SHARED_ICONS / 'MaterialRoundedPaths.kt', REVERB_ICONS):
            for match in re.finditer(r'    private val (\w+): Path by lazy \{.*?\n    \}',
                                     source.read_text(), re.S):
                name = match.group(1)
                self.assertNotIn(name, found, 'Duplicate geometry owner')
                found[name] = hashlib.sha256(match.group().encode()).hexdigest()
        self.assertEqual(PATH_HASHES, found)

    def test_common_api_has_no_reverb_or_runtime_vector_dependency(self):
        for source in SHARED_ICONS.glob('*.kt'):
            text = source.read_text()
            for forbidden in ('smallthingz.ui.reverb', 'androidx.compose', 'PathParser',
                              'createPathFromPathData', 'ImageVector'):
                self.assertNotIn(forbidden, text, str(source))
        self.assertNotIn('PathParser.createPathFromPathData',
                         REVERB_ICONS.read_text())

    def test_browser_parser_oracle_retains_historical_input(self):
        data = (PROVENANCE / 'browser-path.txt').read_bytes()
        self.assertEqual(BROWSER_PATH_SHA256, hashlib.sha256(data).hexdigest())
        oracle = (ROOT / 'src/androidTest/java/smallthingz/ui/icons/MaterialRoundedIconIntegrationTest.kt').read_text()
        self.assertIn(data.decode().strip(), oracle)

    def test_core_has_no_app_adapter_dependencies(self):
        core = ROOT / 'src/main/kotlin'
        for source in core.rglob('*.kt'):
            self.assertNotRegex(source.read_text(), r'\bsmallthingz\.ui\.(?:reverb|inject)\b', str(source))


if __name__ == '__main__':
    unittest.main()
