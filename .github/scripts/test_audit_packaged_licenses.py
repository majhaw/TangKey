# SPDX-License-Identifier: GPL-3.0-only
import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path
from audit_packaged_licenses import REQUIRED, collect, expected_assets


class PackagedLicenseTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.apk = self.root / "fixture.apk"
        self.expected = {name: name.encode() for name in REQUIRED}
        self.expected["assets/licenses/netty/netty-common/ARTIFACT.txt"] = b"fixture"

    def pack(self, files):
        with zipfile.ZipFile(self.apk, "w") as z:
            for name, data in files.items():
                z.writestr(name, data)

    def test_expected_bytes_and_extra_notice_inventory(self):
        self.pack({**self.expected, "META-INF/LICENSE.txt": b"dependency notice"})
        result = collect(self.apk, self.expected)
        by_path = {x["path"]: x for x in result["notices"]}
        self.assertEqual(len(by_path), len(self.expected) + 1)
        self.assertTrue(all(by_path[n]["matchesGeneratedInput"] for n in self.expected))
        self.assertFalse(by_path["META-INF/LICENSE.txt"]["matchesGeneratedInput"])

    def test_missing_and_altered_bytes_fail(self):
        name = "assets/licenses/TangKey-LICENSE.txt"
        for altered in (None, b"different"):
            files = self.expected.copy()
            if altered is None:
                del files[name]
            else:
                files[name] = altered
            self.pack(files)
            with self.assertRaises(ValueError):
                collect(self.apk, self.expected)

    def test_duplicate_entry_fails(self):
        self.pack(self.expected)
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(self.apk, "a") as z:
                z.writestr("assets/licenses/TangKey-LICENSE.txt", b"duplicate")
        with self.assertRaises(ValueError):
            collect(self.apk, self.expected)

    def test_generated_assets_require_all_expected_roots(self):
        for name, data in self.expected.items():
            path = self.root / name.removeprefix("assets/")
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
        self.assertEqual(expected_assets([self.root]), self.expected)
        (self.root / "licenses/OpenSSL-LICENSE.txt").unlink()
        with self.assertRaises(ValueError):
            expected_assets([self.root])


if __name__ == "__main__":
    unittest.main()
