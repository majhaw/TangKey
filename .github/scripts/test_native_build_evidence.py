#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from native_build_evidence import ABIS, FLAGS, REVIEWED_FLAGS, config, digest, verify, compare_reports

class NativeEvidenceTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.jni = self.root / "jni.c"
        self.jni.write_bytes(b"synthetic")
        self.records = self.root / "records"
        self.records.mkdir()
        self.debug, self.release = self.root / "debug.apk", self.root / "release.apk"
        for apk in (self.debug, self.release):
            with zipfile.ZipFile(apk, "w") as z:
                for abi in ABIS:
                    z.writestr(f"lib/{abi}/libtangkey_ecmr.so", abi.encode())
        for abi, (target, width) in ABIS.items():
            data = {"abi": abi, "target": target, "pointerBytes": width,
                    "configurationFlags": dict(REVIEWED_FLAGS),
                    "configurationSha256": "1"*64, "libcryptoArchiveSha256": "2"*64,
                    "jniSourceSha256": digest(self.jni),
                    "cryptoElfSha256": hashlib.sha256(abi.encode()).hexdigest()}
            (self.records / (abi + ".json")).write_text(json.dumps(data))

    def verify(self):
        return verify(self.records, self.debug, self.release, self.jni)

    def test_selected_macros_and_pointer_width(self):
        flags = config("#define __SIZEOF_POINTER__ 8\n#define OPENSSL_NO_EC_NISTP_64_GCC_128\n#define OPENSSL_THREADS\n#define OTHER /private/path", "arm64-v8a")
        self.assertTrue(flags["OPENSSL_NO_EC_NISTP_64_GCC_128"])
        self.assertEqual(set(FLAGS), set(flags))
        for bad in ("", "#define __SIZEOF_POINTER__ 4", "#define __SIZEOF_POINTER__ 8\n#define OPENSSL_NO_EC",
                    "#define __SIZEOF_POINTER__ 8\n#define __SIZEOF_POINTER__ 8"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                config(bad, "arm64-v8a")

    def test_reviewed_configuration_drift_rejected(self):
        for key in FLAGS:
            with self.subTest(key=key):
                flags = dict(REVIEWED_FLAGS)
                flags[key] = not flags[key]
                macros = "#define __SIZEOF_POINTER__ 8\n" + "\n".join(
                    "#define " + flag for flag, enabled in flags.items() if enabled)
                with self.assertRaises(ValueError):
                    config(macros, "arm64-v8a")
                path = self.records / "arm64-v8a.json"
                record = json.loads(path.read_text())
                record["configurationFlags"] = flags
                path.write_text(json.dumps(record))
                with self.assertRaises(ValueError):
                    self.verify()
        record["configurationFlags"] = dict(REVIEWED_FLAGS)
        path.write_text(json.dumps(record))
        self.verify()

    def test_all_abi_records_and_both_apks(self):
        result = self.verify()
        self.assertEqual(set(ABIS), {record["abi"] for record in result["abis"]})
        self.assertEqual(digest(self.release), result["releaseApkSha256"])

    def test_missing_and_changed_record(self):
        p = self.records / "x86.json"
        old = p.read_text()
        p.unlink()
        with self.assertRaises(ValueError):
            self.verify()
        record = json.loads(old)
        record["jniSourceSha256"] = "0"*64
        p.write_text(json.dumps(record))
        with self.assertRaises(ValueError):
            self.verify()

    def test_packaged_bytes_mismatch(self):
        with zipfile.ZipFile(self.release, "w") as z:
            for abi in ABIS:
                z.writestr(f"lib/{abi}/libtangkey_ecmr.so", b"changed")
        with self.assertRaises(ValueError):
            self.verify()

    def test_comparison_reports_identical_and_different_outputs(self):
        baseline = self.verify()
        candidate = json.loads(json.dumps(baseline))
        result = compare_reports(baseline, candidate)
        self.assertFalse(any(r["reviewRequired"] for r in result["abis"]))
        candidate["abis"][0]["libcryptoArchiveSha256"] = "3" * 64
        candidate["abis"][0]["cryptoElfSha256"] = "4" * 64
        candidate["abis"][1]["jniSourceSha256"] = "5" * 64
        result = compare_reports(baseline, candidate)["abis"]
        self.assertEqual(result[0]["changedRecordedInputs"], [])
        self.assertEqual(result[0]["changedRecordedOutputs"], ["cryptoElfSha256", "libcryptoArchiveSha256"])
        self.assertTrue(result[0]["reviewRequired"])
        self.assertEqual(result[1]["changedRecordedInputs"], ["jniSourceSha256"])
        self.assertEqual(result[1]["changedRecordedOutputs"], [])
        self.assertTrue(result[1]["reviewRequired"])
        self.assertFalse(result[2]["reviewRequired"])

    def test_comparison_rejects_malformed_evidence(self):
        baseline = self.verify()
        for key, value in (("abi", "x86"), ("target", "wrong"), ("pointerBytes", 8.0),
                           ("cryptoElfSha256", "invalid"), ("configurationFlags", {})):
            candidate = json.loads(json.dumps(baseline))
            candidate["abis"][0][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                compare_reports(baseline, candidate)
        candidate = json.loads(json.dumps(baseline))
        candidate["abis"].pop()
        with self.assertRaises(ValueError):
            compare_reports(baseline, candidate)
        candidate = json.loads(json.dumps(baseline))
        candidate["format"] = True
        with self.assertRaises(ValueError):
            compare_reports(baseline, candidate)

if __name__ == "__main__":
    unittest.main()
