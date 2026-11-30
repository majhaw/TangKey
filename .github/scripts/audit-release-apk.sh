#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
: "${ANDROID_HOME:?Android SDK required}"
apk=android-app/build/outputs/apk/release/android-app-release-unsigned.apk
report=android-app/build/reports/tangkey
mkdir -p "$report"
analyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
tools="$ANDROID_HOME/build-tools/37.0.0"
test -s "$apk"
test -s "$report/release-runtime-inventory.json"
"$tools/zipalign" -c -P 16 -v 4 "$apk" > "$report/release-alignment.txt"
"$analyzer" manifest print "$apk" > "$report/release-manifest.xml"
"$analyzer" resources xml --file /res/xml/backup_rules.xml "$apk" > "$report/release-backup.xml"
"$analyzer" resources xml --file /res/xml/data_extraction_rules.xml "$apk" > "$report/release-data-extraction.xml"
"$analyzer" dex packages --defined-only "$apk" > "$report/release-dex.txt"
python3 .github/scripts/verify_release_manifest.py "$report/release-manifest.xml" "$report/release-backup.xml" "$report/release-data-extraction.xml"
python3 - <<'PY'
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile
root = Path("android-app/build/reports/tangkey")
dex = (root/"release-dex.txt").read_text()
for name in ("LoopbackQualificationService", "IngressCapabilityProbe", "WifiBindDiagnostic",
             "WifiListenerDiagnostic", "ExperimentalIdentityOperations", "QualificationActivityJournal", "NettyLoopbackServer"):
    if name in dex:
        raise SystemExit("Unexpected diagnostic class: " + name)
for name in ("TangRecoveryService", "SecureRestoreActivity", "SecureBackupActivity"):
    if name not in dex:
        raise SystemExit("Missing product class: " + name)
nm = Path(os.environ["ANDROID_HOME"])/"ndk/30.0.16248370/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
symbols = {
    "libtangkey_ingress_probe.so": {"Java_io_github_majhaw_tangkey_security_BoundWifiNative_runNative"},
    "libtangkey_ecmr.so": {"Java_io_github_majhaw_tangkey_core_OpenSslEcmrCandidate_multiplyNative",
                          "Java_io_github_majhaw_tangkey_core_OpenSslEcmrCandidate_versionNative"},
}
abis = ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
expected = {f"lib/{abi}/{name}" for abi in abis for name in symbols}
apk = Path("android-app/build/outputs/apk/release/android-app-release-unsigned.apk")
records = []
with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as tmp:
    names = z.namelist()
    assert len(names) == len(set(names)), "Duplicate ZIP entry"
    actual = {n for n in names if n.startswith("lib/") and n.endswith(".so")}
    assert expected <= actual, "Missing product native library"
    for n in sorted(actual):
        raw = z.read(n)
        record = {"path": n, "sha256": hashlib.sha256(raw).hexdigest()}
        if n in expected:
            target = Path(tmp)/Path(n).name
            target.write_bytes(raw)
            output = subprocess.check_output([str(nm), "-D", "--defined-only", str(target)], text=True)
            exports = {line.split()[-1] for line in output.splitlines() if line.strip()}
            assert exports == symbols[target.name], "Unexpected exports: " + n
            record["exports"] = sorted(exports)
        records.append(record)
    for n in ("assets/licenses/OpenSSL-LICENSE.txt", "assets/licenses/OpenSSL-SOURCE.txt",
              "assets/licenses/TangKey-LICENSE.txt", "assets/licenses/netty/upstream/LICENSE.txt",
              "assets/licenses/netty/upstream/NOTICE.txt"):
        assert n in names and z.read(n), "Missing license: " + n
inventory = json.loads((root/"release-runtime-inventory.json").read_text())
assert inventory["artifacts"], "Empty dependency inventory"
assert not any(node["ref"] == "project::transport-qualification" for node in inventory["components"]), "Qualification transport in release graph"
(root/"release-packaged-native.json").write_text(json.dumps({
    "apkSha256": hashlib.sha256(apk.read_bytes()).hexdigest(), "libraries": records
}, indent=2) + "\n")
print("Packaged product native exports and license presence verified; unsigned candidate only.")
PY
python3 .github/scripts/test_create_sbom.py
python3 .github/scripts/create_sbom.py "$report/release-runtime-inventory.json" "$report/release-packaged-native.json" "$report/release-runtime.cdx.json"
python3 .github/scripts/test_scan_runtime_advisories.py
python3 .github/scripts/scan_runtime_advisories.py "$report/release-runtime-inventory.json" "$report/release-runtime-advisories.json"
python3 .github/scripts/test_audit_packaged_licenses.py
python3 .github/scripts/audit_packaged_licenses.py "$apk" "$report/release-packaged-licenses.json" \
  --native-assets android-app/build/generated/tangkey-native/assets \
  --netty-assets transport-netty/build/generated/netty-notices/assets \
  --inventory "$report/release-runtime-inventory.json"
python3 .github/scripts/test_verify_runtime_origins.py
python3 .github/scripts/verify_runtime_origins.py "$report/release-runtime-inventory.json" "$report/release-runtime-origins.json"
