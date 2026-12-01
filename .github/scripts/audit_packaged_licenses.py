#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Verify license assets against build inputs and inventory packaged notices.

This checks byte provenance, not completeness of upstream legal obligations.
"""
import argparse
import hashlib
import json
import re
import zipfile
from pathlib import Path, PurePosixPath

MAX_NOTICE = 16 * 1024 * 1024
REQUIRED = {
    "assets/licenses/TangKey-LICENSE.txt",
    "assets/licenses/OpenSSL-LICENSE.txt",
    "assets/licenses/OpenSSL-SOURCE.txt",
    "assets/licenses/netty/upstream/LICENSE.txt",
    "assets/licenses/netty/upstream/NOTICE.txt",
}


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def expected_assets(roots):
    entries = {}
    for root in roots:
        require((root / "licenses").is_dir(), "Missing generated license root")
        for path in sorted((root / "licenses").rglob("*")):
            require(not path.is_symlink(), "Unexpected symlink in generated licenses")
            if not path.is_file():
                continue
            name = "assets/" + path.relative_to(root).as_posix()
            require(name not in entries and 0 < path.stat().st_size <= MAX_NOTICE,
                    "Duplicate or invalid generated license: " + name)
            entries[name] = path.read_bytes()
    require(REQUIRED <= set(entries), "Missing required generated license")
    require(any(n.startswith("assets/licenses/netty/") and n.endswith("/ARTIFACT.txt")
                for n in entries), "Missing Netty artifact notices")
    return entries


def is_notice(name):
    if name.startswith("assets/licenses/"):
        return True
    if not name.upper().startswith("META-INF/"):
        return False
    parts = PurePosixPath(name).parts[1:]
    return any(part.upper().startswith(("LICENSE", "NOTICE", "COPYING", "DEPENDENCIES"))
               for part in parts)


def collect(apk, expected):
    require(REQUIRED <= set(expected), "Missing required license evidence")
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "Duplicate APK entry")
        require(set(expected) <= set(names), "Missing generated license in APK")
        records = []
        for name in sorted(n for n in names if not n.endswith("/") and is_notice(n)):
            info = z.getinfo(name)
            require(0 < info.file_size <= MAX_NOTICE, "Invalid packaged notice size: " + name)
            raw = z.read(info)
            if name in expected:
                require(raw == expected[name], "Altered packaged license: " + name)
            records.append({"path": name, "bytes": len(raw),
                            "sha256": hashlib.sha256(raw).hexdigest(),
                            "matchesGeneratedInput": name in expected})
        require(set(expected) <= {x["path"] for x in records}, "Uninventoried generated license")
    return {"format": "tangkey-packaged-licenses-v1",
            "apkSha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
            "notices": records,
            "scope": "byte equality for generated assets; inventory of packaged META-INF "
                     "notices; no complete license or legal clearance"}


def verify_openssl_attribution(source, expected, debug):
    require(isinstance(source, dict) and source.get("name") == "OpenSSL"
            and source.get("license") == "Apache-2.0", "Invalid OpenSSL source identity")
    version = source.get("version")
    sha = source.get("sourceSha256")
    require(isinstance(version, str) and re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version)
            and isinstance(sha, str) and re.fullmatch(r"[0-9a-f]{64}", sha),
            "Invalid OpenSSL source pin")
    url = f"https://github.com/openssl/openssl/releases/download/openssl-{version}/openssl-{version}.tar.gz"
    require(source.get("source") == url, "OpenSSL source URL mismatch")
    notice = "assets/licenses/OpenSSL-SOURCE.txt"
    license_path = "assets/licenses/OpenSSL-LICENSE.txt"
    canonical = (f"OpenSSL {version} (Apache-2.0)\nSource: {url}\nSHA-256: {sha}\n"
                 "TangKey source and build instructions: https://github.com/majhaw/TangKey\n").encode()
    require(expected.get(notice) == canonical, "OpenSSL source attribution inconsistent with resolved inventory")
    records = []
    with zipfile.ZipFile(debug) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "Duplicate Debug APK entry")
        for name in (notice, license_path):
            require(name in expected and name in names and 0 < z.getinfo(name).file_size <= MAX_NOTICE,
                    "Missing or invalid Debug OpenSSL notice")
            raw = z.read(name)
            require(raw == expected[name], "Altered Debug OpenSSL notice: " + name)
            records.append({"path": name, "sha256": hashlib.sha256(raw).hexdigest()})
    return {"name": "OpenSSL", "version": version, "license": source["license"], "source": url,
            "sourceSha256": sha, "debugNotices": records}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--native-assets", type=Path, required=True)
    parser.add_argument("--netty-assets", type=Path, required=True)
    parser.add_argument("--inventory", type=Path, required=True)
    parser.add_argument("--debug-apk", type=Path, required=True)
    args = parser.parse_args()
    expected = expected_assets([args.native_assets, args.netty_assets])
    require(expected["assets/licenses/TangKey-LICENSE.txt"] == Path("LICENSE").read_bytes(),
            "TangKey license differs from source")
    for path in Path("transport-netty/licenses/upstream").rglob("*"):
        if path.is_file():
            name = "assets/licenses/netty/upstream/" + path.relative_to(
                Path("transport-netty/licenses/upstream")).as_posix()
            require(expected.get(name) == path.read_bytes(), "Netty upstream notice mismatch: " + name)
    source = json.loads(args.inventory.read_text())["nativeSourceCandidate"]
    attribution = verify_openssl_attribution(source, expected, args.debug_apk)
    result = collect(args.apk, expected)
    result["debugApkSha256"] = hashlib.sha256(args.debug_apk.read_bytes()).hexdigest()
    result["opensslSource"] = attribution
    args.output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    print(f"Verified {len(expected)} generated license assets; "
          f"inventoried {len(result['notices'])} packaged notice files")


if __name__ == "__main__":
    main()
