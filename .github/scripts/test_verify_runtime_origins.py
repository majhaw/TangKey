# SPDX-License-Identifier: GPL-3.0-only
import hashlib
import json
import unittest
import io
import urllib.error
from unittest.mock import patch
from verify_runtime_origins import CENTRAL, GOOGLE, artifact_origin, verify, download, retry_delay

DATA = b"fixture artifact"
H = hashlib.sha256(DATA).hexdigest()


def entry(group="example", name="lib", filename="lib-1.jar"):
    return {"kind": "maven", "group": group, "name": name, "version": "1",
            "ref": f"maven:{group}:{name}:1", "file": filename, "sha256": H}


def metadata(files):
    return json.dumps({"component": {"group": "androidx.example", "module": "lib-android", "version": "1"},
                       "variants": [{"files": files}]}).encode()


class RuntimeOriginsTest(unittest.TestCase):
    def test_bounded_transient_http_retry(self):
        url = CENTRAL + "example/lib/1/lib-1.jar"
        def error(code, headers=None):
            return urllib.error.HTTPError(url, code, "fixture", headers, io.BytesIO())
        with patch("verify_runtime_origins.urllib.request.build_opener") as build:
            opener = build.return_value
            response = opener.open.return_value.__enter__.return_value
            response.status = 200
            response.read.return_value = DATA
            opener.open.side_effect = [error(429, {"Retry-After": "3"}), error(503), opener.open.return_value]
            waits = []
            self.assertEqual(download(url, 100, sleep=waits.append), DATA)
            self.assertEqual(waits, [3, 4])
            self.assertEqual(opener.open.call_count, 3)

    def test_permanent_http_and_exhaustion_fail_closed(self):
        url = CENTRAL + "example/lib/1/lib-1.jar"
        for status, count in ((403, 1), (404, 1), (503, 4)):
            with patch("verify_runtime_origins.urllib.request.build_opener") as build:
                opener = build.return_value
                opener.open.side_effect = [urllib.error.HTTPError(url, status, "fixture", {}, io.BytesIO())
                                           for _ in range(count)]
                waits = []
                with self.assertRaisesRegex(ValueError, f"Maven HTTP {status} after {count}"):
                    download(url, 100, sleep=waits.append)
                self.assertEqual(opener.open.call_count, count)
                self.assertEqual(waits, [] if count == 1 else [2, 4, 8])

    def test_invalid_retry_delay_and_non_http_failure_are_not_retried(self):
        for value in ("invalid", "31", "-1"):
            with self.assertRaises(ValueError):
                retry_delay(value, 0)
        url = CENTRAL + "example/lib/1/lib-1.jar"
        with patch("verify_runtime_origins.urllib.request.build_opener") as build:
            opener = build.return_value
            opener.open.side_effect = ValueError("Unexpected Maven repository redirect")
            with self.assertRaisesRegex(ValueError, "redirect"):
                download(url, 100, sleep=lambda _: self.fail("Unexpected retry"))
            self.assertEqual(opener.open.call_count, 1)

    def test_canonical_file(self):
        def fetch(url, limit):
            self.assertEqual(url, CENTRAL + "example/lib/1/lib-1.jar")
            return DATA
        self.assertEqual(artifact_origin(entry(), fetch)["sha256"], H)

    def test_renamed_android_file_uses_exact_metadata_mapping(self):
        item = entry("androidx.example", "lib-android", "lib.aar")
        root = GOOGLE + "androidx/example/lib-android/1/"
        def fetch(url, limit):
            if url == root + "lib-android-1.module":
                return metadata([{"name": "lib.aar", "url": "lib-android-1.aar", "sha256": H}])
            self.assertEqual(url, root + "lib-android-1.aar")
            return DATA
        result = artifact_origin(item, fetch)
        self.assertEqual(result["source"], root + "lib-android-1.aar")
        self.assertIsNotNone(result["moduleMetadataSha256"])

    def test_android_variant_reciprocal_metadata_owner(self):
        item = entry("androidx.example", "lib-android", "lib.aar")
        base = GOOGLE + "androidx/example/"
        child = {"component": {"group": "androidx.example", "module": "lib", "version": "1",
                               "url": "../../lib/1/lib-1.module"},
                 "variants": [{"files": [{"name": "lib.aar", "url": "lib-android-1.aar", "sha256": H}]}]}
        parent = {"component": {"group": "androidx.example", "module": "lib", "version": "1"},
                  "variants": [{"available-at": {"group": "androidx.example", "module": "lib-android",
                                                "version": "1", "url": "../../lib-android/1/lib-android-1.module"}}]}
        def fetch(url, limit):
            if url == base + "lib-android/1/lib-android-1.module":
                return json.dumps(child).encode()
            if url == base + "lib/1/lib-1.module":
                return json.dumps(parent).encode()
            self.assertEqual(url, base + "lib-android/1/lib-android-1.aar")
            return DATA
        graph = {"maven:androidx.example:lib:1"}
        result = artifact_origin(item, fetch, graph)
        self.assertEqual(result["moduleMetadataOwner"]["ref"], next(iter(graph)))
        with self.assertRaises(ValueError):
            artifact_origin(item, fetch)
        parent["variants"][0]["available-at"]["url"] = "../../other/1/other-1.module"
        with self.assertRaises(ValueError):
            artifact_origin(item, fetch, graph)
        child["component"]["url"] = "https://example.invalid/lib.module"
        with self.assertRaises(ValueError):
            artifact_origin(item, fetch, graph)

    def test_mismatch_and_unsafe_coordinates_fail(self):
        with self.assertRaises(ValueError):
            artifact_origin(entry(), lambda *_: b"different")
        with self.assertRaises(ValueError):
            artifact_origin(entry(filename="../lib.jar"), lambda *_: self.fail("download"))

    def test_ambiguous_or_unsafe_metadata_mapping_fails(self):
        item = entry("androidx.example", "lib-android", "lib.aar")
        for files in ([{"name": "lib.aar", "url": "../outside.aar"}],
                      [{"name": "lib.aar", "url": "one.aar"}, {"name": "lib.aar", "url": "two.aar"}],
                      [{"name": "lib.aar", "url": "lib-android-1.aar", "sha256": "0" * 64}], []):
            with self.assertRaises(ValueError):
                artifact_origin(item, lambda *_: metadata(files))

    def test_graph_only_nodes_are_explicit(self):
        item = entry()
        bom = entry(name="bom", filename="bom-1.jar")
        inv = {"format": "tangkey-runtime-inventory-v2", "components": [item, bom], "artifacts": [item]}
        result = verify(inv, lambda *_: DATA)
        self.assertEqual(len(result["artifacts"]), 1)
        self.assertEqual(result["graphOnlyMavenComponents"], [bom["ref"]])
        inv["artifacts"].append(item)
        with self.assertRaises(ValueError):
            verify(inv, lambda *_: self.fail("download"))


if __name__ == "__main__":
    unittest.main()
