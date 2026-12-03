# RC5 physical acceptance results — 2026-12-03

Maintainer-reported on TangKey 1.0.0-rc.5.1057 signed Release-test, SHA256 3c60c42cd6ec15a4ab2ba04b65a4d13d03f37ed4cd5fcf77e9003e080a757755, full qualification 47003317611 (560 tracked checks PASS), main d44ef6906adb6d8a7b623f9f7fe17ac25ad5bc71, qualified tree c19812834fba3ae4e0b1a1415713a817aeae1a9a. Reported physical results, not independent reproduction.

## RC5-01 — 6/6 PASS, no observations
1. PASS in-place installation without uninstall or error.
2. PASS About TangKey exact version/build.
3. PASS all cryptographic generations preserved.
4. PASS settings preserved.
5. PASS Recovery does not start automatically.
6. PASS Allow screenshots and text copying disabled after update.

## RC5-02 — 8/8 PASS, no observations
1. PASS F12 return from Backup & restore.
2. PASS F12 return from Advanced key management.
3. PASS F13 direct backup access.
4. PASS F15 return from backups.
5. PASS F15 return from Advanced key management.
6. PASS F15 return from Review Android permissions.
7. PASS F15 return from Network settings.
8. PASS F14 network labels harmonized.

## RC5-03 — 10/10 PASS, no observations
1. PASS default protection.
2. PASS F18 Copy build information.
3. PASS F18 Copy provider report.
4. PASS F18 Copy diagnostic report.
5. PASS biometric enablement.
6. PASS F17 continuous selection in main UI.
7. PASS F16 deselection in main UI.
8. PASS F17 continuous selection in native activity.
9. PASS F16 deselection in native activity.
10. PASS revocation and explicit copy non-regression.

## RC5-04 — 11/12 PASS as reported; reservations on 4, 5, 10; 11 FAIL
All F19.
1. PASS operation order.
2. PASS archive selection instructions.
3. PASS first picker cancellation.
4. PASS Export to Clipboard; reservation: credential no longer displayed on screen as in RC3.
5. PASS clipboard backup verification; reservation: generations not displayed for comparison; Choose archive button appears after verification.
6. PASS Export to File.
7. PASS second picker cancellation.
8. PASS full export to two files.
9. PASS file backup verification.
10. PASS native replacement behavior; reservation: archive exported to toto.txt, same file selected for credential, Android requested overwrite confirmation, maintainer accepted, identity archive overwritten by credential.
11. FAIL identical destinations.
12. PASS removal of RC4 replacement options.
Additional requirement: Import encrypted identity must signal and refuse an identity identical to the current identity.

Total 35/36 declared PASS, 1 FAIL (97.2%); three PASS controls have explicit reservations. F12–F18 physical checks PASS without reservation. F19 native RC3 selection contract accepted, but same-destination integrity remains blocking. No overall RC5 physical acceptance, production approval, independent restore or Pi boot PASS inferred. Prior results retain their scope.

## Proposed next correction identifiers (F20–F24)
F20 (blocking): reject aliased archive/credential destinations before destructive credential write; preserve exact RC3 native picker and its native naming/replacement/cancellation effects, no custom replacement mechanism, cleanup or compensation. The qualified code CredentialTransfer.distinctDocuments compares URI equality and document IDs under the same authority; differing IDs/authorities do not establish distinct backing storage. The observed collision escaped the guard. Exact returned URIs/provider/underlying file identity and point of truncation are not observed. Investigate non-destructive backing-file identity checks, canonicalization and provider-specific contracts; fail closed where separation cannot be established reliably, validate before any app write and guard credential write; retain final readback/authentication. Do not promise universal alias detection or atomicity across arbitrary providers. Test distinct URI aliases to same backing file, existing-file overwrite selection, distinct same-name files in different directories, separate providers and refusal paths without destructive writes. Existing sole backups must never be used in tests.
F21: restore visible recovery credential on successful clipboard export as RC3 displayed it, retain automatic verified clipboard transfer and no manual re-entry/copy confirmation. Reuse scoped secret display lifecycle protections and wiping; no logs, saved state or persistent plaintext; preserve existing screenshot authorization contract.
F22: on successful current backup verification, show authenticated generation fingerprints (active and retained, ordered) and explicit comparison result. Current code verifies internally but returns Unit and discards public details. No independent restore inferred.
F23: dedicated successful verification result screen with Close, no Choose encrypted archive reappearing automatically. Existing show(message) after clearing archive causes the reported button.
F24: explicitly reject authenticated archive whose full ordered public identity generations equal current identity; no mutation or confirmation path. Enforce at import preparation and actual store mutation boundary, preserving legitimate different identity import and verification of identical backups. Current verifyCurrentArchive uses IdentityImportSession.prepare, so do not add unconditional equality rejection there that breaks verification. Distinguish verify-only and import intents. Compare authenticated exact active/retained generation structure, not filename or encrypted bytes; clear temporary secret data on refusal.

These identifiers are an engineering decomposition, not a new qualified implementation. No source modifications, CI, merge or signing for this documentation-only recording. SR-101/SR-203 unresolved, actual Pi boot deferred / NOT RUN. No production authorization.

### RC6 maintainer-approved F20 simplification (2026-12-03)
The maintainer explicitly replaces the proposed descriptor/inode separation mechanism with mandatory export extensions: archive .tkb and credential .txt, case-insensitive, nonblank basename, actual provider-returned OpenableColumns.DISPLAY_NAME; unavailable or wrong names rejected before any application export write. Both native RC3 ACTION_CREATE_DOCUMENT pickers, naming, replacement and cancellation effects unchanged. No descriptor/inode restrictions, cleanup, compensation or new picker. Retain URI/document-ID guard, transient grants, deferred writes, name recheck before credential write, final cryptographic readback. Imports/verification of older filenames unrestricted. This is intentionally a simpler rule, not a proof of physical separation for arbitrary provider aliases/hardlinks. F21–F24 remain in the candidate. Six new instrumented test methods (five SecureBackupScreen, one KeyringStore); expected 216 API29 / 140 API36 / 1 VPN / 179 JVM / 35 policy = 571 tracked checks. No execution claimed. RC6 floor 1057, version namespace and signer guard synchronized. New compilation necessary for blocking RC5 defect and grouped functional corrections. SR-101/SR-203 unresolved, actual Pi boot deferred, no production approval.
