#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Capture actual per-ABI build evidence; bind it to both packaged crypto ELFs."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import zipfile

ABIS = {"arm64-v8a": ("android-arm64", 8), "armeabi-v7a": ("android-arm", 4),
        "x86_64": ("android-x86_64", 8), "x86": ("android-x86", 4)}
FLAGS = ("OPENSSL_NO_EC_NISTP_64_GCC_128", "OPENSSL_NO_ASM", "OPENSSL_NO_SECURE_MEMORY",
         "OPENSSL_NO_EC", "OPENSSL_NO_ECDSA", "OPENSSL_NO_ECDH", "OPENSSL_THREADS")
# Observed on all four qualified 1037 ABIs. Refuse unreviewed drift, not
# a claim of runtime dispatch, constant time or initialized secure heap.
REVIEWED_FLAGS = {key: key in ("OPENSSL_NO_EC_NISTP_64_GCC_128", "OPENSSL_THREADS") for key in FLAGS}
HASH = re.compile(r"[0-9a-f]{64}")
FIELDS = {"abi", "target", "pointerBytes", "configurationFlags", "configurationSha256",
          "libcryptoArchiveSha256", "jniSourceSha256", "cryptoElfSha256"}

def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()

def require_reviewed_flags(flags):
    if (not isinstance(flags, dict) or set(flags) != set(FLAGS)
            or any(type(value) is not bool for value in flags.values())
            or flags != REVIEWED_FLAGS):
        raise ValueError("Unreviewed OpenSSL configuration flags")

def config(macros, abi):
    definitions = {}
    for line in macros.splitlines():
        match = re.fullmatch(r"#define ([A-Za-z_][A-Za-z_0-9]*)(?: (.*))?", line)
        if match and match.group(1) in (*FLAGS, "__SIZEOF_POINTER__"):
            key = match.group(1)
            if key in definitions:
                raise ValueError("Duplicate selected macro")
            definitions[key] = match.group(2)
    if definitions.get("__SIZEOF_POINTER__") != str(ABIS[abi][1]):
        raise ValueError("Unexpected target pointer width")
    flags = {key: key in definitions for key in FLAGS}
    require_reviewed_flags(flags)
    return flags

def capture(abi, compiler, source, jni, elf):
    macros = subprocess.check_output(
        [compiler, "-std=c17", "-I" + str(source / "include"), "-dM", "-E",
         "-include", "openssl/configuration.h", "-x", "c", "/dev/null"],
        text=True, timeout=30)
    target, width = ABIS[abi]
    return {"abi": abi, "target": target, "pointerBytes": width, "configurationFlags": config(macros, abi),
            "configurationSha256": digest(source / "include/openssl/configuration.h"),
            "libcryptoArchiveSha256": digest(source / "libcrypto.a"),
            "jniSourceSha256": digest(jni), "cryptoElfSha256": digest(elf)}

def verify(directory, debug, release, jni):
    if {p.name for p in directory.iterdir()} != {abi + ".json" for abi in ABIS}:
        raise ValueError("Missing or unexpected ABI evidence")
    expected_jni = digest(jni)
    result = []
    with zipfile.ZipFile(debug) as d, zipfile.ZipFile(release) as r:
        for apk in (d, r):
            if len(apk.namelist()) != len(set(apk.namelist())):
                raise ValueError("Duplicate APK entry")
        for abi, (target, width) in ABIS.items():
            raw = (directory / (abi + ".json")).read_bytes()
            if len(raw) > 4096:
                raise ValueError("Oversized build evidence")
            record = json.loads(raw)
            if (set(record) != FIELDS or record["abi"] != abi or record["target"] != target
                    or type(record["pointerBytes"]) is not int or record["pointerBytes"] != width):
                raise ValueError("Invalid ABI evidence identity")
            flags = record["configurationFlags"]
            require_reviewed_flags(flags)
            if any(not isinstance(record[key], str) or not HASH.fullmatch(record[key])
                   for key in ("configurationSha256", "libcryptoArchiveSha256", "jniSourceSha256", "cryptoElfSha256")):
                raise ValueError("Invalid build digest")
            if record["jniSourceSha256"] != expected_jni:
                raise ValueError("JNI source digest mismatch")
            member = f"lib/{abi}/libtangkey_ecmr.so"
            for apk in (d, r):
                info = apk.getinfo(member)
                if not 0 < info.file_size <= 64 * 1024 * 1024:
                    raise ValueError("Invalid packaged crypto size")
                if hashlib.sha256(apk.read(info)).hexdigest() != record["cryptoElfSha256"]:
                    raise ValueError("Packaged crypto ELF differs from recorded build")
            result.append(record)
    return {"format": 1, "scope": "selected build-time configuration macros and input/output digests; not runtime branch or constant-time proof",
            "debugApkSha256": digest(debug), "releaseApkSha256": digest(release), "abis": result}

DIGEST_FIELDS = ("configurationSha256", "libcryptoArchiveSha256", "jniSourceSha256", "cryptoElfSha256")

def compare_reports(baseline, candidate):
    """Compare recorded evidence, not all build inputs or artifact provenance."""
    def indexed(report):
        if (not isinstance(report, dict) or type(report.get("format")) is not int
                or report["format"] != 1 or not isinstance(report.get("abis"), list)
                or len(report["abis"]) != len(ABIS)):
            raise ValueError("Invalid native evidence report")
        for key in ("debugApkSha256", "releaseApkSha256"):
            if not isinstance(report.get(key), str) or not HASH.fullmatch(report[key]):
                raise ValueError("Invalid APK digest")
        records = {}
        for record in report["abis"]:
            if not isinstance(record, dict) or set(record) != FIELDS:
                raise ValueError("Invalid ABI record")
            abi = record["abi"]
            if not isinstance(abi, str) or abi not in ABIS or abi in records:
                raise ValueError("Invalid or duplicate ABI")
            target, width = ABIS[abi]
            if (record["target"] != target or type(record["pointerBytes"]) is not int
                    or record["pointerBytes"] != width):
                raise ValueError("Invalid ABI evidence identity")
            require_reviewed_flags(record["configurationFlags"])
            if any(not isinstance(record[key], str) or not HASH.fullmatch(record[key])
                   for key in DIGEST_FIELDS):
                raise ValueError("Invalid build digest")
            records[abi] = record
        return records

    before, after = indexed(baseline), indexed(candidate)
    results = []
    for abi in ABIS:
        changed = sorted(key for key in FIELDS if before[abi][key] != after[abi][key])
        inputs = sorted(set(changed) & {"configurationSha256", "jniSourceSha256", "configurationFlags"})
        outputs = sorted(set(changed) & {"libcryptoArchiveSha256", "cryptoElfSha256"})
        results.append({"abi": abi, "changedRecordedInputs": inputs, "changedRecordedOutputs": outputs,
                        "reviewRequired": bool(changed)})
    return {"format": 1, "scope": "recorded input/output comparison only; not provenance or reproducibility proof",
            "baselineReleaseApkSha256": baseline["releaseApkSha256"],
            "candidateReleaseApkSha256": candidate["releaseApkSha256"], "abis": results}

def main():
    parser = argparse.ArgumentParser()
    subs = parser.add_subparsers(dest="command", required=True)
    c = subs.add_parser("capture")
    c.add_argument("--abi", choices=ABIS, required=True)
    c.add_argument("--compiler", required=True)
    c.add_argument("--source", type=Path, required=True)
    c.add_argument("--jni", type=Path, required=True)
    c.add_argument("--elf", type=Path, required=True)
    c.add_argument("--output", type=Path, required=True)
    v = subs.add_parser("verify")
    v.add_argument("--directory", type=Path, required=True)
    v.add_argument("--debug", type=Path, required=True)
    v.add_argument("--release", type=Path, required=True)
    v.add_argument("--jni", type=Path, required=True)
    v.add_argument("--output", type=Path, required=True)
    d = subs.add_parser("compare")
    d.add_argument("--baseline", type=Path, required=True)
    d.add_argument("--candidate", type=Path, required=True)
    d.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "capture":
        data = capture(args.abi, args.compiler, args.source, args.jni, args.elf)
    elif args.command == "verify":
        data = verify(args.directory, args.debug, args.release, args.jni)
    else:
        data = compare_reports(json.loads(args.baseline.read_bytes()), json.loads(args.candidate.read_bytes()))
    args.output.write_text(json.dumps(data, sort_keys=True, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
