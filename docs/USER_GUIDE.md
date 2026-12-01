# TangKey RC2 candidate — user guide (pending qualification)

TangKey is a local Tang endpoint for controlled testing, not an authenticated client identity service. A client holding a valid Tang-bound recovery object may recover while the trusted LAN service is authorized. SSID/BSSID and IP allowlists are network restrictions, not cryptographic client authentication. Do not expose the endpoint to the Internet, use real disks or assume recovery availability. Keep a separately tested fallback passphrase.

## First use

1. Home shows service state and a read-only setup overview. Select Keys, choose Initialize identity and confirm Create identity, or use Open secure key management to import an independently verified archive. A readable existing identity can be replaced only after authenticating the archive and explicitly reviewing all old/new fingerprints. Never clear application data to repair unavailable identity; use separately confirmed identity deletion if intended.
2. In secure key management choose Review identity for export, compare every active/retained fingerprint, Confirm identity and choose archive, choose a new document, Copy recovery credential, Continue to confirmation, Paste recovery credential and Confirm recovery credential. Keep archive and credential separately; clear clipboard afterwards. Readback and confirmation do not prove independent recovery or durable storage. Verify an independent restore and compare all fingerprints.
3. Settings: Request precise location access, Open location settings if needed, and Request local network access on API 37+ if required. Use the single green Allow recovery notifications action when unavailable; after denial it opens Android settings. When allowed it reads Manage recovery notifications. Detect current Wi-Fi, Add current Wi-Fi to trusted profiles, Save settings and confirm the draft. Configure TCP port (default 9090) and optional exact private IPv4 client restrictions. Empty restricted list denies all. Check server readiness is read-only.
4. Set Temporary duration (1–900 seconds) and Save duration. Boot option is off unless explicitly selected; modern Android uses a restart reminder, API 29 may attempt automatic recovery subject to restrictions.

## Operate

Home: Automatic, Temporary or Biometric (API 30+ strong biometrics) and Enable test recovery. Temporary and biometric grants are bounded by original approval deadline and verified network epoch. They do not resume after network change or reboot. Automatic may wait and resume on trusted network; notification/permission/identity loss stops recovery. Optional local DNS-SD is off by default (API 33+). Discovery is not authorization.

Copy Clevis command copies the pinned URL and signing thumbprint only when the current published state is listening. Stop server immediately or notification Stop revokes authorization; check port closure independently. Activity shows volatile sanitized outcomes and HTTP counters, not a durable audit log. A fully written 2xx response is counted as accepted, not proof of client receipt. Copy diagnostic report does not export keys or credentials.

## Identity lifecycle and migration

Stop Recovery before any mutation; if stopping is incomplete, mutations remain blocked. Verify current identity backup authenticates a complete archive against current public generations without changing keys. Rotate retains prior keys; Choose active generation selects an existing key without generating one; Delete a generation requires confirmation and an explicit successor if deleting the active generation with other keys remaining. Delete all identity removes only local identity material, not settings. Deleting the last generation is equivalent to deleting all identity. Keep a verified backup and independent LUKS fallback; deleting or replacing a key may prevent access to disks. The import credential is entered once for authentication, then the exact fingerprints are reviewed and confirmed within the foreground session. Cancellation, pause or expiry requires reauthentication. No automatic repair. Restart Recovery explicitly after a mutation and use the newly displayed Clevis command.

Debug and release have different Android package IDs and Keystore/storage boundaries. Release cannot read debug storage in place. Preserve debug installation, export and independently validate its complete encrypted archive; restore into pristine release, compare all generation fingerprints and reproduce settings manually. Do not uninstall or erase either installation until independent recovery and fallback are established.

## Qualification status

Development candidate, not an authorized production release. Follow the exact-artifact physical campaign only after successful automated qualification and a verified nonproduction signed candidate. Production signing and release require explicit maintainer approval.

For Temporary or Biometric, review the observed SSID/BSSID shown before Enable test recovery. A changed observation is never substituted for the reviewed epoch; only the configured trusted profile is accepted. If the observation is unavailable, review Settings. No authorization is created by opening the review.

Home → Setup guide opens the guided first-use checklist. Manage keys and Open secure key management route to existing identity and protected backup workflows; Configure network opens Settings. Refresh setup status rereads advisory state without enabling recovery. The guide never claims an independent backup restore has passed or that the current network is authorized.

A separately named release-variant test APK may be signed with the dedicated nonproduction certificate only after exact-tree qualification. It has the product package ID but cannot be upgraded in place to a differently signed production APK. Preserve an independently verified complete backup and fallback and plan migration explicitly; never treat it as a production release.


Home shows a pinned `clevis encrypt tang` command and a separately labelled LUKS2 binding template when the current published listener has a valid endpoint and signing thumbprint. Copy LUKS2 binding template leaves the device placeholder unchanged. This is not a ready-to-run command: binding changes the LUKS header, and requires independently identified disposable test storage, a verified separate fallback and the grouped qualification procedure. Never replace the placeholder with a real system volume. TangKey does not choose a device or execute Linux commands. A copied command is only a snapshot and does not guarantee future availability.


Settings > Appearance selects System, Light or Dark; System follows Android. This preference affects only presentation. From Setup guide, Android Back returns from Manage keys or Configure network to the guide; returning from secure key management also reopens it, with a fresh read-only check. Ordinary bottom-tab navigation leaves the guide route.

## Existing VPN (experimental candidate; API 33+)
Connect WireGuard or another eligible external VPN first. In Settings, enter the phone's private tunnel IPv4 address (without prefix) under VPN local IPv4 address, and the exact actual private client IPv4 addresses under Allowed VPN client IPv4 addresses, one per line; Save settings and confirm. The Pi may be routed from a different private subnet. If NAT is used the actual socket peer can differ; do not broaden the allowlist blindly. In Home, choose VPN automatic, VPN temporary or VPN biometric, review the live tunnel/address and all allowed clients, and confirm Enable VPN test recovery. Biometric requires strong authentication. Automatic recovery lasts only while the same observed session remains authorized; observed loss/change, Stop, restart or permission loss requires new confirmation. VPN does not request Wi-Fi location and does not use DNS-SD or boot auto-start; notification/local-network requirements still apply. Do not infer peer identity from tunnel labels or IPs. Use the displayed pinned Clevis command and interop-tests/physical-smoke.py only with disposable data and independent fallback; do not expose the port publicly. A successful ping does not prove TCP or ingress isolation. Qualification is specific to the exact APK; see the current qualification record.


## Build identification and key-management screen
Settings > About TangKey reports the installed version code, build number, variant, native provider and exact source provenance. Every newly qualified CI build gets a monotonically increasing number within the pinned workflow; local builds are marked local and are not distributable. Signing/reuse never changes the number. The single green notification action says Allow recovery notifications when unavailable or Manage recovery notifications when available. After a denied request, the same button opens Android settings; return to refresh actual state. The key management menu contains only general actions and is capturable; selecting an operation opens the separate protected window. Do not capture or share credentials, public identity fingerprints, network identifiers or archive paths. Backup and independent fallback remain recommended safety precautions; explicit confirmation, not compulsory backup verification, gates the authorized identity mutations.


No release claim: this guide describes candidate operation only. Actual Pi boot/fallback and final provider disposition remain acceptance gates. Record only sanitized build information and test outcomes, never credentials, fingerprints, network identifiers or archive paths in public reports.


## Offline cryptographic provider self-check (RC1, pending qualification)
After the verified single Release-test RC handover, stop Recovery and open Settings > Cryptographic provider self-check > Run provider self-check. Uses synthetic keys only, no saved identity, disk or network access. Foreground-only with explicit cancellation, normal service reservation, bounded exploratory timing. Copy provider report includes only synthetic results and public build provenance. Functional PASS is not proof of constant time. Debug-only network diagnostics and mutation/reset hooks remain excluded from Release. Do not install or run a new campaign before exact verified RC handover.
