#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Bind packaged AndroidX graphics ELF hashes to the independently verified AAR.

AGP can strip debug symbols. Only byte equality or a reproducible pinned NDK
llvm-strip --strip-unneeded transformation is accepted; never waive mismatches.
"""
import argparse
import hashlib
import io
import json
import subprocess
import tempfile
import zipfile
from pathlib import Path

from verify_runtime_origins import artifact_origin, download, require

GROUP = "androidx.graphics"
NAME = "graphics-path"
LIBRARY = "libandroidx.graphics.path.so"
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
EXPECTED = {f"lib/{abi}/{LIBRARY}" for abi in ABIS}
MAX_ELF = 16 * 1024 * 1024


def sha(data):
    return hashlib.sha256(data).hexdigest()


def strip_elf(data, executable):
    with tempfile.TemporaryDirectory() as work:
        path = Path(work) / LIBRARY
        path.write_bytes(data)
        subprocess.run([str(executable), "--strip-unneeded", str(path)],
                       check=True, timeout=30, capture_output=True)
        require(0 < path.stat().st_size <= MAX_ELF, "Invalid stripped ELF size")
        return path.read_bytes()


def compare(inventory, origins, packaged, fetch=download, strip=None):
    entries = [a for a in inventory["artifacts"]
               if a["kind"] == "maven" and a["group"] == GROUP and a["name"] == NAME]
    require(len(entries) == 1, "Expected exactly one graphics-path AAR")
    entry = entries[0]
    require(entry["file"].endswith(".aar"), "Expected graphics-path AAR")
    recorded = [a for a in origins["artifacts"] if a["ref"] == entry["ref"]]
    require(len(recorded) == 1, "Missing unique graphics-path origin")
    raw = None

    def capture(url, limit):
        nonlocal raw
        data = fetch(url, limit)
        if url.endswith(".aar"):
            require(raw is None, "Ambiguous graphics AAR download")
            raw = data
        return data

    origin = artifact_origin(entry, capture, frozenset(n["ref"] for n in inventory["components"]))
    require(origin == recorded[0] and raw is not None and sha(raw) == entry["sha256"],
            "Graphics AAR origin evidence changed")
    records = {a["path"]: a for a in packaged["libraries"]}
    require(len(records) == len(packaged["libraries"]), "Duplicate packaged native entry")
    require({p for p in records if p.endswith("/" + LIBRARY)} == EXPECTED,
            "Unexpected packaged graphics ABI set")
    results = []
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "Duplicate graphics AAR entry")
        expected = {p.replace("lib/", "jni/", 1) for p in EXPECTED}
        actual = {n for n in names if n.startswith("jni/") and n.endswith(".so")}
        require(actual == expected, "Unexpected native graphics AAR layout")
        for path in sorted(EXPECTED):
            member = path.replace("lib/", "jni/", 1)
            require(0 < z.getinfo(member).file_size <= MAX_ELF, "Invalid graphics ELF size")
            data = z.read(member)
            require(data.startswith(b"\x7fELF"), "Invalid source ELF")
            source_hash = sha(data)
            target = records[path]["sha256"]
            if source_hash == target:
                method = "byte-identical"
            else:
                require(strip is not None, "Graphics ELF byte mismatch")
                require(sha(strip(data)) == target, "Graphics ELF transformation mismatch")
                method = "llvm-strip --strip-unneeded"
            results.append({"path": path, "sourceEntry": member, "sourceSha256": source_hash,
                            "packagedSha256": target, "method": method})
    return {"format": "tangkey-graphics-origin-v1", "source": origin,
            "apkSha256": packaged["apkSha256"], "libraries": results}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inventory", type=Path)
    parser.add_argument("origins", type=Path)
    parser.add_argument("packaged", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--llvm-strip", type=Path, required=True)
    args = parser.parse_args()
    raw = args.inventory.read_bytes()
    origins = json.loads(args.origins.read_text())
    require(origins["inventorySha256"] == sha(raw), "Origin report inventory mismatch")
    result = compare(json.loads(raw), origins, json.loads(args.packaged.read_text()),
                     strip=lambda data: strip_elf(data, args.llvm_strip))
    result["inventorySha256"] = sha(raw)
    args.output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    print("Verified graphics-path AAR-to-APK ELF provenance for all four ABIs")


if __name__ == "__main__":
    main()
