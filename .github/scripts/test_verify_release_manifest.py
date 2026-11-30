#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import unittest
import xml.etree.ElementTree as ET
from verify_release_manifest import A, PACKAGE, PERMISSIONS, DOMAINS, check_manifest, check_backup


def manifest():
    root = ET.Element("manifest", {"package": PACKAGE})
    ET.SubElement(root, "uses-sdk", {A+"minSdkVersion": "29", A+"targetSdkVersion": "37"})
    for permission in sorted(PERMISSIONS):
        ET.SubElement(root, "uses-permission", {A+"name": "android.permission."+permission})
    app = ET.SubElement(root, "application", {A+"allowBackup":"false",
                        A+"fullBackupContent":"@xml/backup_rules",
                        A+"dataExtractionRules":"@xml/data_extraction_rules"})
    main = ET.SubElement(app, "activity", {A+"name":".MainActivity", A+"exported":"true"})
    intent = ET.SubElement(main, "intent-filter")
    ET.SubElement(intent, "action", {A+"name":"android.intent.action.MAIN"})
    ET.SubElement(intent, "category", {A+"name":"android.intent.category.LAUNCHER"})
    for name in ("SecureRestoreActivity", "SecureBackupActivity"):
        ET.SubElement(app, "activity", {A+"name":"."+name, A+"exported":"false",
                                       A+"excludeFromRecents":"true"})
    ET.SubElement(app, "service", {A+"name":".TangRecoveryService", A+"exported":"false",
                                  A+"foregroundServiceType":"connectedDevice|location", A+"stopWithTask":"false"})
    receiver = ET.SubElement(app, "receiver", {A+"name":".RecoveryBootReceiver", A+"exported":"false"})
    ET.SubElement(ET.SubElement(receiver, "intent-filter"), "action",
                  {A+"name":"android.intent.action.BOOT_COMPLETED"})
    return root


def exclusions(root):
    for domain in sorted(DOMAINS):
        ET.SubElement(root, "exclude", {"domain":domain, "path":"."})
    return root


class ReleaseManifestTest(unittest.TestCase):
    def test_expected_manifest(self):
        check_manifest(manifest())

    def test_exact_androidx_private_startup_and_signature_permission(self):
        root = manifest()
        name = PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        ET.SubElement(root, "uses-permission", {A+"name": name})
        permission = ET.SubElement(root, "permission", {A+"name": name, A+"protectionLevel": "signature"})
        provider = ET.SubElement(root.find("application"), "provider", {
            A+"name":"androidx.startup.InitializationProvider", A+"exported":"false",
            A+"authorities":PACKAGE+".androidx-startup"})
        meta = ET.SubElement(provider, "meta-data", {
            A+"name":"androidx.lifecycle.ProcessLifecycleInitializer", A+"value":"androidx.startup"})
        check_manifest(root)
        permission.set(A+"protectionLevel", "normal")
        with self.assertRaises(ValueError): check_manifest(root)
        permission.set(A+"protectionLevel", "signature")
        provider.set(A+"exported", "true")
        with self.assertRaises(ValueError): check_manifest(root)
        provider.set(A+"exported", "false")
        meta.set(A+"name", "unreviewed.Initializer")
        with self.assertRaises(ValueError): check_manifest(root)

    def test_debug_identity_and_flags_denied(self):
        root = manifest()
        root.set("package", PACKAGE+".debug")
        with self.assertRaises(ValueError): check_manifest(root)
        for flag in ("debuggable", "testOnly", "directBootAware", "usesCleartextTraffic", "allowBackup"):
            root = manifest()
            root.find("application").set(A+flag, "true")
            with self.assertRaises(ValueError): check_manifest(root)

    def test_unreviewed_permission_denied(self):
        root = manifest()
        ET.SubElement(root,"uses-permission",{A+"name":"android.permission.ACCESS_BACKGROUND_LOCATION"})
        with self.assertRaises(ValueError): check_manifest(root)

    def test_unreviewed_component_and_export_denied(self):
        root = manifest()
        ET.SubElement(root.find("application"),"service",
                      {A+"name":".LoopbackQualificationService", A+"exported":"false"})
        with self.assertRaises(ValueError): check_manifest(root)
        root = manifest()
        root.find("application/service").set(A+"exported","true")
        with self.assertRaises(ValueError): check_manifest(root)

    def test_profile_install_receiver_never_allowed_even_if_private(self):
        for exported in ("true", "false"):
            root = manifest()
            ET.SubElement(root.find("application"), "receiver", {
                A+"name": "androidx.profileinstaller.ProfileInstallReceiver",
                A+"exported": exported, A+"permission": "android.permission.DUMP"})
            with self.assertRaises(ValueError): check_manifest(root)

    def test_backup_exclusions_complete(self):
        legacy = exclusions(ET.Element("full-backup-content"))
        modern = ET.Element("data-extraction-rules")
        exclusions(ET.SubElement(modern,"cloud-backup"))
        transfer = exclusions(ET.SubElement(modern,"device-transfer"))
        check_backup(legacy, modern)
        transfer.remove(transfer[0])
        with self.assertRaises(ValueError): check_backup(legacy, modern)

    def test_direct_boot_and_external_intent_denied(self):
        root = manifest()
        root.find("application/service").set(A+"directBootAware","true")
        with self.assertRaises(ValueError): check_manifest(root)
        root = manifest()
        ET.SubElement(root.find("application/activity/intent-filter"), "data", {A+"scheme":"https"})
        with self.assertRaises(ValueError): check_manifest(root)


if __name__ == "__main__":
    unittest.main(verbosity=2)
