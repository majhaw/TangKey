# SPDX-License-Identifier: GPL-3.0-only
import io
import unittest
import zipfile

from verify_graphics_origin import EXPECTED, GROUP, NAME, compare, sha
from verify_runtime_origins import GOOGLE, artifact_origin

ELF = b"\x7fELFfixture"


def fixture(extra=None):
    stream = io.BytesIO()
    with zipfile.ZipFile(stream, "w") as z:
        for path in sorted(EXPECTED):
            z.writestr(path.replace("lib/", "jni/", 1), ELF)
        if extra:
            z.writestr(extra, ELF)
    raw = stream.getvalue()
    entry = {"kind": "maven", "group": GROUP, "name": NAME, "version": "1",
             "ref": f"maven:{GROUP}:{NAME}:1", "file": NAME + "-1.aar", "sha256": sha(raw)}
    def fetch(url, limit):
        if url != GOOGLE + "androidx/graphics/graphics-path/1/graphics-path-1.aar":
            raise AssertionError("Unexpected repository source")
        return raw
    inventory = {"artifacts": [entry], "components": [entry]}
    origins = {"artifacts": [artifact_origin(entry, fetch)]}
    packaged = {"apkSha256": "a" * 64,
                "libraries": [{"path": p, "sha256": sha(ELF)} for p in sorted(EXPECTED)]}
    return inventory, origins, packaged, fetch


class GraphicsOriginTest(unittest.TestCase):
    def test_all_abis_byte_identical(self):
        result = compare(*fixture())
        self.assertEqual(len(result["libraries"]), 4)
        self.assertTrue(all(r["method"] == "byte-identical" for r in result["libraries"]))

    def test_reproducible_strip_and_wrong_bytes(self):
        inv, origins, packaged, fetch = fixture()
        packaged["libraries"][0]["sha256"] = sha(b"stripped")
        result = compare(inv, origins, packaged, fetch, lambda _: b"stripped")
        self.assertEqual(result["libraries"][0]["method"], "llvm-strip --strip-unneeded")
        with self.assertRaises(ValueError):
            compare(inv, origins, packaged, fetch, lambda _: b"wrong")

    def test_unreviewed_source_library_rejected(self):
        with self.assertRaises(ValueError):
            compare(*fixture("jni/x86/libunexpected.so"))

    def test_missing_packaged_abi_and_changed_origin_rejected(self):
        inv, origins, packaged, fetch = fixture()
        packaged["libraries"].pop()
        with self.assertRaises(ValueError):
            compare(inv, origins, packaged, fetch)
        inv, origins, packaged, fetch = fixture()
        origins["artifacts"][0]["sha256"] = "0" * 64
        with self.assertRaises(ValueError):
            compare(inv, origins, packaged, fetch)


if __name__ == "__main__":
    unittest.main()
