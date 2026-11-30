# SPDX-License-Identifier: GPL-3.0-only
import unittest
from create_sbom import generate

H = "a" * 64


def fixture():
    inventory = {"format": "tangkey-runtime-inventory-v2", "root": "app",
                 "components": [{"ref":"app", "kind":"project", "name":":android-app", "dependsOn":["m"]},
                                {"ref":"m", "kind":"maven", "group":"g", "name":"n", "version":"1", "dependsOn":[]}],
                 "artifacts":[{"ref":"m", "file":"n.jar", "sha256":H}],
                 "nativeSourceCandidate":{"name":"OpenSSL", "version":"4.1.0", "license":"Apache-2.0",
                                          "source":"https://example.invalid/openssl.tar.gz", "sourceSha256":H}}
    packaged = {"apkSha256":H, "libraries":[{"path":f"lib/{abi}/{name}", "sha256":H}
                for abi in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
                for name in ("libtangkey_ecmr.so", "libtangkey_ingress_probe.so")]}
    return inventory, packaged


class SbomTest(unittest.TestCase):
    def test_graph_and_native_source(self):
        a, b = fixture()
        result = generate(a, b)
        self.assertEqual(result, generate(a, b))
        self.assertEqual(result["specVersion"], "1.6")
        self.assertEqual(len(result["components"]), 10)
        edges = {x["ref"]:x["dependsOn"] for x in result["dependencies"]}
        self.assertEqual(edges["apk:lib/x86/libtangkey_ecmr.so"], ["source:openssl:4.1.0"])
        self.assertIn("m", edges["app"])

    def test_dangling_dependency_rejected(self):
        a, b = fixture()
        a["components"][0]["dependsOn"].append("absent")
        with self.assertRaises(ValueError): generate(a, b)

    def test_missing_native_or_invalid_digest_rejected(self):
        a, b = fixture()
        b["libraries"].pop()
        with self.assertRaises(ValueError): generate(a, b)
        a, b = fixture()
        a["artifacts"][0]["sha256"] = "bad"
        with self.assertRaises(ValueError): generate(a, b)

    def test_unresolved_artifact_rejected(self):
        a, b = fixture()
        a["artifacts"][0]["ref"] = "unknown"
        with self.assertRaises(ValueError): generate(a, b)


if __name__ == "__main__": unittest.main()
