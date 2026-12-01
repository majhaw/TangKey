# SPDX-License-Identifier: GPL-3.0-only
import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path
from audit_packaged_licenses import REQUIRED, collect, expected_assets, verify_openssl_attribution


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

    def test_openssl_attribution_matches_both_build_inputs_and_debug(self):
        version = "4.1.1"
        url = f"https://github.com/openssl/openssl/releases/download/openssl-{version}/openssl-{version}.tar.gz"
        sha = "a" * 64
        source = {"name": "OpenSSL", "version": version, "license": "Apache-2.0", "source": url, "sourceSha256": sha}
        name = "assets/licenses/OpenSSL-SOURCE.txt"
        notice = (f"OpenSSL {version} (Apache-2.0)\nSource: {url}\nSHA-256: {sha}\n"
                  "TangKey source and build instructions: https://github.com/majhaw/TangKey\n").encode()
        files = {**self.expected, name: notice}
        self.pack(files)
        self.assertEqual(version, verify_openssl_attribution(source, files, self.apk)["version"])
        for bad in ({"version": "4.1.0"}, {"source": "https://example.invalid/archive"}, {"sourceSha256": "b" * 64}):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                verify_openssl_attribution({**source, **bad}, files, self.apk)
        with self.assertRaises(ValueError):
            verify_openssl_attribution(source, {**files, name: notice + b"OpenSSL 4.1.0\n"}, self.apk)
        self.pack({**files, name: b"altered"})
        with self.assertRaises(ValueError):
            verify_openssl_attribution(source, files, self.apk)
        self.pack({key: value for key, value in files.items() if key != name})
        with self.assertRaises(ValueError):
            verify_openssl_attribution(source, files, self.apk)
        self.pack(files)
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(self.apk, "a") as z:
                z.writestr(name, notice)
        with self.assertRaises(ValueError):
            verify_openssl_attribution(source, files, self.apk)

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
