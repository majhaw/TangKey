# TangKey 0.9 development candidate — user guide

TangKey is a local Tang endpoint for controlled testing, not an authenticated client identity service. A client holding a valid Tang-bound recovery object may recover while the trusted LAN service is authorized. SSID/BSSID and IP allowlists are network restrictions, not cryptographic client authentication. Do not expose the endpoint to the Internet, use real disks or assume recovery availability. Keep a separately tested fallback passphrase.

## First use

1. Home shows service state and a read-only setup overview. Select Keys, choose Initialize identity and confirm Create identity, or use Open secure key management to restore an independently verified archive into a pristine identity only. Never clear data to repair unavailable identity.
2. In secure key management choose Review identity for export, compare every active/retained fingerprint, Confirm identity and choose archive, choose a new document, Copy recovery credential, Continue to confirmation, Paste recovery credential and Confirm recovery credential. Keep archive and credential separately; clear clipboard afterwards. Readback and confirmation do not prove independent recovery or durable storage. Verify an independent restore and compare all fingerprints.
3. Settings: Request precise location access, Open location settings if needed, and Request local network access on API 37+ if required. Grant recovery notifications on API 33+. Detect current Wi-Fi, Add current Wi-Fi to trusted profiles, Save settings and confirm the draft. Configure TCP port (default 9090) and optional exact private IPv4 client restrictions. Empty restricted list denies all. Check server readiness is read-only.
4. Set Temporary duration (1–900 seconds) and Save duration. Boot option is off unless explicitly selected; modern Android uses a restart reminder, API 29 may attempt automatic recovery subject to restrictions.

## Operate

Home: Automatic, Temporary or Biometric (API 30+ strong biometrics) and Enable test recovery. Temporary and biometric grants are bounded by original approval deadline and verified network epoch. They do not resume after network change or reboot. Automatic may wait and resume on trusted network; notification/permission/identity loss stops recovery. Optional local DNS-SD is off by default (API 33+). Discovery is not authorization.

Copy Clevis command copies the pinned URL and signing thumbprint only when the current published state is listening. Stop server immediately or notification Stop revokes authorization; check port closure independently. Activity shows volatile sanitized outcomes and HTTP counters, not a durable audit log. A fully written 2xx response is counted as accepted, not proof of client receipt. Copy diagnostic report does not export keys or credentials.

## Identity lifecycle and migration

Stop recovery before changes. Verify current identity backup authenticates a complete archive against current public generations without changing keys. Rotation and retirement require fresh credential presentation after review; retain all prior keys on rotation, migrate every dependent test client and independently prove backup/fallback before retiring an exact retained key. Never retire an active key.

Debug and release have different Android package IDs and Keystore/storage boundaries. Release cannot read debug storage in place. Preserve debug installation, export and independently validate its complete encrypted archive; restore into pristine release, compare all generation fingerprints and reproduce settings manually. Do not uninstall or erase either installation until independent recovery and fallback are established.

## Qualification status

Unqualified development build. Follow the exact-artifact physical campaign only after successful automated qualification and a verified nonproduction signed candidate. Production signing and release require explicit maintainer approval.

For Temporary or Biometric, review the observed SSID/BSSID shown before Enable test recovery. A changed observation is never substituted for the reviewed epoch; only the configured trusted profile is accepted. If the observation is unavailable, review Settings. No authorization is created by opening the review.

Home → Setup guide opens the guided first-use checklist. Manage keys and Open secure key management route to existing identity and protected backup workflows; Configure network opens Settings. Refresh setup status rereads advisory state without enabling recovery. The guide never claims an independent backup restore has passed or that the current network is authorized.

A separately named release-variant test APK may be signed with the dedicated nonproduction certificate only after exact-tree qualification. It has the product package ID but cannot be upgraded in place to a differently signed production APK. Preserve an independently verified complete backup and fallback and plan migration explicitly; never treat it as a production release.


Home shows a pinned `clevis encrypt tang` command and a separately labelled LUKS2 binding template when the current published listener has a valid endpoint and signing thumbprint. Copy LUKS2 binding template leaves the device placeholder unchanged. This is not a ready-to-run command: binding changes the LUKS header, and requires independently identified disposable test storage, a verified separate fallback and the grouped qualification procedure. Never replace the placeholder with a real system volume. TangKey does not choose a device or execute Linux commands. A copied command is only a snapshot and does not guarantee future availability.


### Maintainer feedback and delta-based physical qualification (2026-11-30)
Maintainer reports signed 0.9 debug case 01 PASS with reservations: Android Back gesture from a Setup guide category does not return to the guide; explicit light/dark/system setting missing. Remaining 17 cases not reported, not failures or new passes. The conversational checklist split/reordered earlier cases; do not interpret its numbers as original normative IDs except case 01. Repeated full manual campaigns are not sustainable; retain prior 0.8 observations with their original version and limitations, exact 0.9 automated evidence, and classify each physical requirement by actual change/remaining risk. Automate regressions on CI; request only targeted unresolved real-device tests (automatic/rebind, temporary/biometric and physical network revocation/permission behavior, fresh credential/independent restore and release migration, actual Pi disposable boot/fallback, missing DNS-SD if applicable). Prior passes are historical evidence, not inherited exact-build passes. Do not waive mandatory final physical/security acceptance or repeat an entire checklist for unrelated cosmetic changes; group only impacted cases, keep unperformed cases explicit. Future work: assess automated Android newer-API coverage and bounded client-side disposable JWE smoke harness without disk actions, device access or new privileges; do not assume physical timing or topology can be emulated.
Implement guide-owned return path with Android BackHandler for Keys/Settings and activity-result return for secure backup; explicit bottom-tab navigation cancels guide return, guide dismisses on pause and reloads read-only evidence, no saved credentials/authorization. Add persistent appearance-only System/Light/Dark setting, default System, explicit Compose scheme and native secure-screen platform styles; no network/identity mutation or service restart. Shared preference save verified before applying. Two Android instrumented methods for Back and appearance persistence; expected suite 148, actual new source not yet built or tested. Native secure theme visual and actual gesture still need narrow physical review; no new APK or CI triggered for this single increment. Keep existing signed 0.9 baseline unchanged and batch with next coherent fixes/official provider migration. No production action.

Settings > Appearance selects System, Light or Dark; System follows Android. This preference affects only presentation. From Setup guide, Android Back returns from Manage keys or Configure network to the guide; returning from secure key management also reopens it, with a fresh read-only check. Ordinary bottom-tab navigation leaves the guide route.
