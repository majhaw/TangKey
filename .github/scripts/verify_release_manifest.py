#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Verify decoded *packaged* Android release manifest and backup rules.

Inputs must originate from the same candidate APK, decoded by Android SDK
tools; checking source XML alone does not qualify the packaged application.
This does not verify signatures, native exports, DEX contents or runtime policy.
"""
import argparse
import xml.etree.ElementTree as ET
from pathlib import Path

A = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "io.github.majhaw.tangkey"
PERMISSIONS = {
    "INTERNET", "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE",
    "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "ACCESS_LOCAL_NETWORK",
    "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_CONNECTED_DEVICE",
    "CHANGE_NETWORK_STATE", "FOREGROUND_SERVICE_LOCATION",
    "POST_NOTIFICATIONS", "USE_BIOMETRIC", "RECEIVE_BOOT_COMPLETED",
}
# No background location, broad storage permission, accessibility service,
# cleartext Internet client exception or externally callable recovery component.
COMPONENTS = {
    ("activity", PACKAGE + ".MainActivity"): True,
    ("activity", PACKAGE + ".SecureRestoreActivity"): False,
    ("activity", PACKAGE + ".SecureBackupActivity"): False,
    ("service", PACKAGE + ".TangRecoveryService"): False,
    ("receiver", PACKAGE + ".RecoveryBootReceiver"): False,
}
STARTUP = ("provider", "androidx.startup.InitializationProvider")
STARTUP_METADATA = {
    "androidx.emoji2.text.EmojiCompatInitializer",
    "androidx.lifecycle.ProcessLifecycleInitializer",
    "androidx.profileinstaller.ProfileInstallerInitializer",
}
DYNAMIC_PERMISSION = PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
DOMAINS = {"root", "file", "database", "sharedpref", "external",
           "device_root", "device_file", "device_database", "device_sharedpref"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def one(items, name):
    require(len(items) == 1, "Missing or duplicate " + name)
    return items[0]


def absolute_name(value):
    if value.startswith("."):
        return PACKAGE + value
    if "." not in value:
        return PACKAGE + "." + value
    return value


def check_manifest(root):
    require(root.tag == "manifest" and root.get("package") == PACKAGE,
            "Unexpected application ID")
    sdk = one(root.findall("uses-sdk"), "uses-sdk")
    require(sdk.get(A + "minSdkVersion") == "29" and sdk.get(A + "targetSdkVersion") == "37",
            "Unexpected SDK baseline")
    permissions = [x.get(A + "name") for x in root.findall("uses-permission")]
    expected = {"android.permission." + p for p in PERMISSIONS}
    actual = set(permissions)
    require(len(actual) == len(permissions) and expected <= actual <= expected | {DYNAMIC_PERMISSION},
            "Unexpected permissions; review actual merged manifest")
    declared = root.findall("permission")
    if DYNAMIC_PERMISSION in actual:
        item = one(declared, "AndroidX signature permission")
        require(item.get(A + "name") == DYNAMIC_PERMISSION and
                item.get(A + "protectionLevel") == "signature",
                "Unexpected dynamic receiver permission")
    else:
        require(not declared, "Unexpected declared permission")
    require(not root.findall("permission-group") and not root.findall("permission-tree"),
            "Unexpected declared permission group or tree")
    require(not root.findall("uses-permission-sdk-23"), "Unexpected conditional permissions")
    require(not root.findall("instrumentation"), "Instrumentation in production APK")
    app = one(root.findall("application"), "application")
    require(app.get(A + "allowBackup") == "false", "Platform backup not disabled")
    for attr in ("debuggable", "testOnly", "directBootAware", "usesCleartextTraffic"):
        require(app.get(A + attr, "false") == "false", "Unsafe application flag: " + attr)
    require(app.get(A + "fullBackupContent") == "@xml/backup_rules" and
            app.get(A + "dataExtractionRules") == "@xml/data_extraction_rules",
            "Backup resource reference mismatch; resolve packaged resource names")
    require(app.get(A + "networkSecurityConfig") is None, "Unexpected network security override")
    require(app.get(A + "process") is None and app.get(A + "sharedUserId") is None and
            root.get(A + "sharedUserId") is None, "Unexpected process or shared UID")
    found = {}
    for child in app:
        if child.tag not in {"activity", "activity-alias", "service", "receiver", "provider"}:
            continue
        key = (child.tag, absolute_name(child.get(A + "name", "")))
        require((key in COMPONENTS or key == STARTUP) and key not in found,
                "Unexpected component: " + str(key))
        require(child.get(A + "exported") == str(COMPONENTS.get(key, False)).lower(),
                "Unexpected exposure: " + str(key))
        for attr in ("directBootAware", "isolatedProcess"):
            require(child.get(A + attr, "false") == "false", "Unexpected component flag: " + attr)
        require(child.get(A + "process") is None, "Unexpected component process")
        if key == STARTUP:
            require(child.get(A + "authorities") == PACKAGE + ".androidx-startup" and
                    child.get(A + "grantUriPermissions", "false") == "false" and
                    child.get(A + "multiprocess", "false") == "false",
                    "Unexpected AndroidX startup authority or flags")
            require(all(c.tag == "meta-data" and c.get(A + "name") in STARTUP_METADATA and
                        c.get(A + "value") == "androidx.startup" for c in child),
                    "Unreviewed AndroidX initializer")
            names = [c.get(A + "name") for c in child]
            require(len(names) == len(set(names)), "Duplicate AndroidX initializer")
        found[key] = child
    require(set(COMPONENTS) <= set(found) <= set(COMPONENTS) | {STARTUP},
            "Missing production component")
    service = found[("service", PACKAGE + ".TangRecoveryService")]
    require(set(service.get(A + "foregroundServiceType", "").split("|")) ==
            {"connectedDevice", "location"}, "Unexpected foreground-service types")
    require(service.get(A + "stopWithTask") == "false", "Unexpected service task lifecycle")
    for name in ("SecureRestoreActivity", "SecureBackupActivity"):
        require(found[("activity", PACKAGE + "." + name)].get(A + "excludeFromRecents") == "true",
                "Sensitive activity exposed to recents")
    receiver = found[("receiver", PACKAGE + ".RecoveryBootReceiver")]
    actions = [a.get(A + "name") for a in receiver.findall("intent-filter/action")]
    require(actions == ["android.intent.action.BOOT_COMPLETED"], "Unexpected boot receiver actions")
    launcher = found[("activity", PACKAGE + ".MainActivity")]
    intent = one(launcher.findall("intent-filter"), "launcher filter")
    require([a.get(A + "name") for a in intent.findall("action")] ==
            ["android.intent.action.MAIN"] and
            [a.get(A + "name") for a in intent.findall("category")] ==
            ["android.intent.category.LAUNCHER"] and not intent.findall("data"),
            "Unexpected launcher intent filter")


def check_exclusions(root):
    require(all(c.tag == "exclude" and c.get("path") == "." for c in root),
            "Unexpected backup rule")
    domains = [c.get("domain") for c in root]
    require(len(domains) == len(DOMAINS) and set(domains) == DOMAINS,
            "Incomplete backup exclusion domains")


def check_backup(legacy, modern):
    require(legacy.tag == "full-backup-content", "Invalid legacy backup root")
    check_exclusions(legacy)
    require(modern.tag == "data-extraction-rules" and len(modern) == 2,
            "Invalid modern backup root")
    check_exclusions(one(modern.findall("cloud-backup"), "cloud backup"))
    check_exclusions(one(modern.findall("device-transfer"), "device transfer"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("backup_rules", type=Path)
    parser.add_argument("data_extraction_rules", type=Path)
    args = parser.parse_args()
    check_manifest(ET.parse(args.manifest).getroot())
    check_backup(ET.parse(args.backup_rules).getroot(),
                 ET.parse(args.data_extraction_rules).getroot())
    print("Packaged manifest and backup rule checks passed (not signature/runtime qualification)")


if __name__ == "__main__":
    main()
