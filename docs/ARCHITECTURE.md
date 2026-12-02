# Architecture

Status: proposed; implementation choices must be reviewed against requirements and official references.

## Modules

- tang-core: pure Kotlin/JVM protocol models, strict JWK parsing, provider adapter, thumbprints, ES512 and ECMR.
- tang-server: bounded HTTP transport and routing; invokes a policy gate before recovery. No Android dependencies.
- security: platform-neutral authorization policy, key repository interfaces and injectable monotonic clock.
- android-app: Compose UI, Android Keystore adapter, atomic persistence, connectivity monitoring, foreground service and biometrics.
- interop-tests: official Tang, JOSE and Clevis compatibility checks in Debian 13.
- docs: requirements, protocol, threat model and test plan.

Dependencies point inward: Android integrates core, security and server; server depends on core and policy interfaces. The cryptographic provider is isolated behind a narrow adapter. No provider or HTTP engine is selected until compatibility, licensing, resource limits and side-channel review.

## Recovery sequence

1. Accept connection on authorized interface, apply resource bounds.
2. Validate HTTP route and public JWK.
3. Check current network, authorization, key availability and rate limits.
4. Execute ECMR using the selected exchange key.
5. Recheck policy before emitting the response; discard result if policy changed.
6. Return only protocol-required public material; log minimal local outcome metadata.

## Key lifecycle

Distinguish first initialization from loss/corruption of an existing identity. Encrypt key records with a non-exportable Android Keystore AES key, write atomically, exclude from backup, and load plaintext only when needed. Retain retired exchange keys for existing bindings until explicit retirement. Separate public metadata from private records.

## Android lifecycle

Use an appropriate foreground service and explicit startup/stop controls; default disabled until provisioning and policy setup. Re-evaluate connectivity on changes. Boot startup is conditional on OS permissions, user unlock and foreground-service restrictions. A biometric mode is optional and cannot be assumed to work with unattended boot.

## Build and release

Pure JVM tests run on Linux. Android build and compatible instrumentation use standard GitHub-hosted runners. The first milestone is a minimal clearly labeled debug APK; production signing and releases are separate gated workflows. No paid runner or private cloud runtime.

## Experimental Android identity repository

The debug-only Android repository implements the existing TangKeyOperations interface. Explicit provisioning creates a credential-protected no-backup directory and durable initialization marker before generating a 256-bit AndroidKeyStore AES key. The provider supplies a fresh 96-bit GCM IV; a 128-bit tag authenticates the encrypted fixed-length identity and version/application/namespace AAD. AtomicFile writes only ciphertext; records are read with exact length bounds and never auto-replaced. Both P-521 key pairs are checked against the native candidate and must be distinct. Access is serialized within the single application process. Private scalar buffers are cleared on exit where possible; Java key objects and BigInteger memory cannot be guaranteed cleared. Public identity information is derived on demand, not persisted in a second cache. Keystore backing is reported, not assumed; the provider selects the available security level. No per-operation user authentication is required because unattended recovery after first unlock is a project requirement. This is not yet a production-ready key store: rotation, encrypted export/import, multi-process coordination, rollback protection, physical hardware validation and crash-injection testing remain open. If all app data and the Keystore alias are erased, the previous identity cannot be detected; even then explicit provisioning is required. No UI or service provisions keys in this milestone.

References: https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder , https://developer.android.com/reference/android/util/AtomicFile , https://developer.android.com/privacy-and-security/keystore , https://developer.android.com/identity/data/autobackup .

## Experimental recovery policy

The security module implements the transport-neutral RecoveryPolicy contract. Default mode is disabled on every process start; configuration and grants are in-memory only. Automatic mode requires an exact SSID/BSSID match, an actual directly connected private IPv4 subnet, and an optional exact client-IP allowlist. Initial scope is RFC 1918 IPv4 Wi-Fi only; IPv6, /31 and /32, public ranges, VPN and hotspot are not qualified. No wildcard binding, DNS-based identity, forwarded client headers or implicit trust. Up to 32 trusted profiles and 64 client addresses. SSID/BSSID/IP are spoofable identifiers, not client authentication.

Temporary mode requires a separate explicit grant of 1 second to 15 minutes (provisional bounds); the Android clock adapter uses SystemClock.elapsedRealtime, including deep sleep. Every policy, network epoch, address, permission or grant change invalidates in-flight generations. Every authorization and recheck invokes a trusted network probe. The future platform adapter must return null on uncertainty, check transport, permissions, redacted values and link/interface identity, and invalidate on callbacks even if a later snapshot looks identical. It must enforce the authorized local address at the socket boundary and revalidate before dispatch; callbacks and response emission are not atomic. This milestone has no actual Android Wi-Fi probe, permissions, listener, persisted configuration or biometric approval. These are later gates. No recovery token is serialized or accepted from HTTP clients.

References: https://developer.android.com/reference/android/os/SystemClock , https://developer.android.com/reference/android/net/wifi/WifiInfo , https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback .

## Experimental Android network observer

The debug-only AndroidNetworkMonitor observes the default network and never requests or binds a network or opens a socket. Android 12+ obtains location-sensitive WifiInfo via a FLAG_INCLUDE_LOCATION_INFO callback; Android 10/11 uses the primary WifiManager connection. Callback capabilities, interface, connected IPv4 route and unblocked status must be complete. Each probe independently checks permissions, location setting, active network, transport, link properties and primary WifiInfo, including its IPv4 address. API 31+ requires matching callback identity. Unquoted/hex SSIDs, unavailable identity, multiple IPv4 addresses, incompatible or ambiguous evidence and process network binding fail closed. The deprecated primary connection API is intentionally a conservative corroboration; some devices may refuse all recovery. The callback state is atomic; each event advances an epoch, and a racing callback or failed read denies the probe. Failed corroboration discards accumulated evidence; restart the monitor if fresh callbacks do not arrive. The monitor is single-use and close prevents late callbacks from reopening it.

Only debug declares network state, Wi-Fi state, coarse/fine location and API 37 local network permissions. No permission requests, background location, Internet permission, service or listener are added here. Future caller must manage runtime permission UI, lifecycle and explicit restart; test location access in the chosen foreground-service model. Callback delivery and independent platform reads are not atomic with real network changes; observed epochs revoke permits on the next policy check, but unobserved changes cannot be guaranteed detected. Physical validation, actual socket/interface binding, connection closure and final response recheck remain mandatory before enabling recovery.

References: https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback , https://developer.android.com/reference/android/net/wifi/WifiInfo , https://developer.android.com/privacy-and-security/local-network-permission .

## Experimental identity panel (develop)

The debug-only Compose panel queries the existing repository off the UI thread and exposes only its last observed state, public signing/exchange RFC 7638 SHA-256 thumbprints, and the AES wrapping key's hardware-backing report. Initialization is an explicit confirmed action; the UI boundary rechecks state, and the store independently serializes and checks its durable marker and alias. Unavailable identities cannot be automatically replaced. No reset, rotation, export, backup, network server or recovery is wired. Debug keys are not appropriate for actual disk binding. The status is not authorization and is not continuously refreshed; users can refresh explicitly. An in-progress initialization can finish after Activity disposal; subsequent refresh observes the persisted result. Real UI, process-death, reboot and hardware testing remain separate gates.


## Experimental server settings panel (develop)
The debug-only editor loads settings off the UI thread, distinguishes missing/unavailable/ready and validates bounded port, exact BSSID/SSID profiles, and optional private IPv4 client addresses without DNS. Profile lines use BSSID followed by one delimiter space and the exact SSID. Empty profiles deny all; null client set means no additional client filter and empty explicit set denies all. Saving is explicitly confirmed, preserves the canonical record and compares the complete expected snapshot under the repository's process-wide lock before writing. This avoids stale editor overwrite within the single process; no cross-process or rollback guarantee. Saving does not configure or enable recovery, open a port or restart a service. No automatic repair or reset. UI and physical qualification pending.


## Experimental foreground readiness preflight
The debug UI exposes explicit location and API 37 local-network requests and platform settings links; no automatic permission prompt or background location. A one-shot preflight checks permissions, persisted configuration, identity, corroborated default Wi-Fi and optional on-link client set. It loads settings off UI, creates a disposable monitor, applies configuration only in disabled mode, waits at most twenty 100ms delays for evidence and closes on completion/cancellation. Platform reads may block; results are last-observed snapshots and invalidated on Activity pause/resume or next check, not atomic authorization. No server or real key recovery is enabled. Android version-specific permission dialogs and hardware behavior need qualification.


## Volatile diagnostic activity history
Debug-only, process-local 64-entry bounded journal with immutable snapshots and synchronized writers/clear. Only predefined action and outcome enums and relative monotonic seconds; no raw messages, network identifiers, endpoints, fingerprints, keys, request or response contents. Records completed results observed by explicit UI actions, not every internal operation or cancelled coroutine. No storage, telemetry, persistent audit guarantee or authorization use. UI shows newest entries and can clear them. No production recovery integration.


## Experimental encrypted identity backup boundary
Separate fixed-size 428-byte envelope (TKB version 1, 12-byte IV, 396-byte private payload plus 16-byte GCM tag). Standard JCA AES/GCM/NoPadding, fresh independently generated 32-byte random credential per export, authenticated domain and version; no password support. Credential is returned only to explicit caller, not stored or logged; clear it after use and retain separately from ciphertext. Restore authenticates and validates both P-521 pairs before changing a completely pristine store, then writes existing durable marker and wraps with a new Android Keystore key. Existing, damaged or interrupted identity is never replaced. No actual UI, files, credential transfer, rotation, production use or recovery activation. Exported identity is a clone capable of recovery if misused; retain separate LUKS fallback. In-memory key/provider copies cannot all be erased reliably. Qualification and restore workflow design remain required.


Keyring evolution, explicit backup UI and migration gates are proposed in KEY_LIFECYCLE.md. The current repository still holds exactly one identity and implements no rotation or retirement. Do not enable either until durable format, reference interoperability and recovery continuity are qualified.


## Experimental isolated keyring operations
TKR version 1 plaintext payload: 4-byte magic, one-byte generation count, 1–4 fixed 396-byte validated identities in active-first order (401–1589 bytes). Intended only inside authenticated encryption. Complete pair validation and global uniqueness, lossless conversion from v1 identity, append new active generation without mutation or retirement. Default and active-targeted advertisements carry active public keys only, signed by active key; retained-targeted adds only requested retained signature over same payload. Exact SHA-256 exchange kid selects retained recovery. Unknown and wrong-role identifiers denied. All generation copies cleared where feasible; provider copies remain. No durable migration, all-generation backup or runtime wiring yet.


## Experimental V2 repository and all-generation archive
The same initialized marker and nonexportable AES Keystore alias remain; V1 encrypted records are read unchanged. Explicit confirmed rotation requires exact public Ready snapshot, converts legacy payload and creates new active generation with all earlier bytes retained. Write one bounded authenticated TKI v2 record with fresh provider IV and version as AAD; verify ciphertext readback and complete public snapshot. No parallel active pointer or old-record fallback. Existing V1 backup remains supported; TKB v2 uses separate authenticated domain and bounded complete ring with fresh random independent credential. Restore validates all keys before reservation and uses fresh wrapper. No auto-migration, active runtime, rotation/backup UI or retirement. AtomicFile is not a rollback-protection mechanism; power-loss and failure injection remain unqualified.


Encrypted archive IO boundary on develop: bounded version/length shape checks, content:// only, snapshot ciphertext, write with explicit truncation mode and verify exact readback after close. Never receives a credential or decrypted keyring; no authentication or provider durability guarantee, no auto retry or cleanup. Existing identity panel shows retained public thumbprints without enabling actions. Physical provider and credential transfer qualification pending.


#26 corrective increment: listener owns default-network callback for diagnostic lifetime and unregisters in finally; callback latches loss/default switch/blocked/ineligible capability without synchronous network reads, Wi-Fi state independently gates live candidate. Split native failures into poll/accept4/peer/poll-events stages, preserve native errors. Foreground permission/location status refresh while resumed every 500ms off UI, invalidate changed result. Explicit AP detection through existing corroborated monitor with bounded wait, fresh-match check before adding to editable draft, no save until confirmation. Display release/API and wrapping-key explanation; no automatic trust or server activation.


Backup action boundary uses exact expected Ready snapshot under repository lock. Single-use session accepts only ciphertext writer; credential presentation after verified write, mutable lowercase hexadecimal characters returned once, independent reentry consumed/cleared, completion or abort wipes owned credential. Five-minute monotonic expiry is checked on calls, not background timer. Restore preview authenticates full V1/V2 archive before returning public identities plus digest; confirmation reauthenticates same bytes with new input, requires pristine target and repository check. Actual secure UI, provider lifecycle and credential transfer not wired; caller must close/wipe, no guaranteed zeroization or durable backup proof.


Backup export WRITING phase isolates provider IO from credential lock. Explicit close wipes owned credential even during blocked write; late provider completion cannot resurrect session. Encrypted bytes may remain after cancellation. Expiry is still call-driven, UI must actively close on lifecycle loss. No claim of platform IO cancellation or complete erasure.


## Maintainer-directed credential transfer and restore UI (unqualified)
The maintainer explicitly replaced the custom hexadecimal keypad with standard copy/paste or credential-file import. Export copies only on explicit request after verified archive readback, labels clipboard content sensitive, and confirms using a masked standard Android EditText/paste action. Restore selects the encrypted archive, then accepts clipboard/keyboard or a separate content:// credential text file (64 lowercase ASCII hex characters, optional LF/CRLF). File reads bounded to 67 bytes, no persistent URI permission or secret files created by TangKey. Authenticate a public preview before explicit confirmation; re-read archive and re-enter or re-read credential file for confirmation; existing pristine-target and digest checks remain. Picker may retain only URI/public preview, not credential input. Clipboard is deliberately not automatically cleared to permit saving separately; warn user to clear it after use. Android/IME/clipboard/provider copies and plaintext key file storage are residual risks. An explicitly started restore transaction may finish after pause; stale UI suppressed, no automatic retry or repair. Two prior keypad tests replaced, two file parser tests added; 113 instrumentation / 217 application + 8 CI expected, no compilation or CI yet. Actual copy/paste, file picker, lifecycle and restore UI physical tests pending. No real recovery or rotation.


## 0.8 transport integration foundation (2026-11-29)
Extract existing strict Netty HTTP request assembly into a shared one-request parser; existing loopback handler uses identical framing, body bounds and actual peer. Prepare it for a native interface-bound socket runtime without custom HTTP parsing. Carry verified interface name and prefix from callback/live corroborated WifiObservationGate through WifiLink and RecoveryBinding; malformed interface names deny, optional field preserves platform-neutral fake tests but real ingress must require it. One policy regression added (57 policy tests expected, 234 application / 18 CI policy at this develop stage); no CI run yet, no LAN server enabled. Next implement single-owner native socket transport with bounded I/O, child interface and endpoint rechecks, independent response guard and stop/closure, then foreground service and UI. Do not substitute address-only Java socket binding.


## Bounded native HTTP codec prepared (2026-11-29)
Add NativeHttpCodec using Netty HttpRequestDecoder and HttpResponseEncoder on an I/O-owned EmbeddedChannel, shared strict request assembler, bounded input/chunks/output, one request, actual socket peer, deterministic release of buffers. No sockets or key operations in codec. Three JVM regressions for fragmented input/actual peer, malformed framing, pipelining/response bounds (13 transport tests expected, 237 application /18 policy tests expected on develop). Pending build and qualification; native socket integration and service not yet active. No CI triggered.


## Native Wi-Fi transport I/O owner (2026-11-29)
Prepare persistent native listener on exact corroborated RFC1918 IPv4 address, configured port and SO_BINDTODEVICE (readback listener/accepted child), no fallback, one JNI I/O owner and one accepted child at a time, backlog 8. No fd escapes JNI. Validate actual child endpoint and on-link peer, bounded 4096-byte reads, five-second CLOCK_BOOTTIME child deadline, poll at most 100ms, independent callback checks before accept/read/response and each send; no critical JVM array across I/O, no response on invalid callback. Kotlin callback interface separates codec/crypto from socket ownership; actual runtime callback implementation and service pending. Native export allowlist updated. No build or physical qualification yet; alternate-ingress and revocation residual race (kernel-accepted bytes cannot be recalled) remain. No live recovery activated.


## Android native listener callback integration (2026-11-29)
BoundWifiListener implements ManagedRecoveryListener around single-owner JNI, actual peer supplied by native child endpoint verification, shared strict NativeHttpCodec, per-child BoundTangDispatcher and shared RecoveryBudget. A process-wide one-worker zero-queue executor keeps crypto off I/O; child deadline, live binding, native readback and original final policy guard rechecked before emission. Socket child closure invalidates late replies and clears wire bytes where feasible; a stuck provider occupies its sole worker and denies new crypto. Open waits for verified ready, close cancels and joins native owner; terminal uncertain cleanup blocks another native owner in process. No foreground service wired yet; no LAN activation or test execution. Need lifecycle reconcile on native termination even when policy unchanged, mutation interlock for identity/settings, permissions, notification/emergency stop, service tests and physical alternate ingress before live qualification.


## Runtime mutation interlock and listener health (2026-11-29)
Reserve a primary-store lease before service reads or sockets; all primary identity mutations and settings writes acquire the same interlock before their repository locks, reject while serving, isolated test namespaces unchanged. Stop/release only after proven listener closure; failure retains lease. Bound listener checks service-level atomic cancellation in addition to policy, exposes health; lifecycle stops/fails if native owner dies while binding remains current. Next foreground service and UI; no LAN activation yet, no tests executed. Need exercise lock order, service stop and healthy/unhealthy transitions in grouped suite.


## Experimental integrated foreground service (2026-11-29)
Wire debug-only TangRecoveryService and dashboard controls, explicit automatic/temporary 5-minute mode from visible activity, notification with stop, START_NOT_STICKY, no automatic boot. Require precise Wi-Fi identity/location and local network permissions, notification availability, initialized exact identity and nonempty trust settings. Reserve store interlock, configure fresh disabled policy, open interface-bound listener only after authorization, reconcile network and temporary expiry, stop on unhealthy listener, missing permissions/notification or inaccessible identity. Pinned Clevis command displayed only with listener state; placeholder disposable device, no actual disk use. FGS connectedDevice|location declared to support while-in-use Wi-Fi observation after visible start; physical locked-screen behavior remains unknown. Android official FGS service-types and restrictions-bg-start references. Add native termination policy test and two instrumentation interlock tests: 58 policy, 131 Android instrumentation, 240 application +18 CI expected. Version code 800, version 0.8.0-alpha (not feature-complete or released). No CI or installation triggered; remaining 0.8 features include retirement, biometrics, boot restrictions, discovery, dashboard cleanup, release acceptance and full integration review. No claim that LAN runtime is qualified.


## Optional Android authorization, reboot and discovery (2026-11-29)
Strong platform biometric prompt API30+ provides one foreground epoch authorization for a bounded five-minute temporary grant; cancel/pause/stale success denied, no weaker fallback or persisted grant. Optional boot preference defaults off; API29 may start fresh automatic mode after BOOT_COMPLETED/first unlock if prerequisites permit, modern Android uses notification reminder and visible explicit start because background location is not requested (official Android FGS while-in-use restrictions). No temporary grant survives boot. Optional DNS-SD per explicit start defaults off, API33+ network-specific NsdServiceInfo.setNetwork, standard HTTP service type with path=/adv/protocol=tang, no fingerprint or all-interface fallback; unregister on listener change/stop, asynchronous cache staleness and Clevis name resolution unverified. Two instrumentation gate tests added (134 instrumentation, 244 application +18 CI policy expected). No actual reboot/discovery/biometric evidence or build yet. Official references: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start ; https://developer.android.com/reference/android/net/nsd/NsdServiceInfo ; https://developer.android.com/develop/connectivity/wifi/use-nsd . Remaining integration review, physical safety acceptance, UI coherence and release variant. No CI or PR triggered.


### Debug/reference transport isolation (develop; fifth PR snapshot unchanged)
Source audit found NettyLoopbackServer inside the shared transport-netty JAR despite the Android loopback Service being debug-only. Move the existing loopback adapter and all ten tests unchanged into transport-qualification; only Android debug and host interop depend on it. Keep NativeHttpCodec, strict decoder configuration and HttpRequestAssembler in shared transport-netty; expose only the framing-only Kotlin API across the module boundary (no socket or authorization authority). Netty dependency versions, actual socket/policy path and upstream license assets unchanged. CI explicitly executes and counts three codec and ten qualification tests separately, still thirteen total; both JDK/Netty Clevis paths retained. Packaged release audit rejects NettyLoopbackServer DEX classes and transport-qualification in the resolved graph. New layout uncompiled/unqualified until next coherent milestone update. No requirement relaxation, runtime dependency additions or release action.

## External VPN extension — candidate architecture (2026-11-30)
Maintainer approved VPN support before 1.0; ICMP Pi to Android via Freebox/WireGuard observed by maintainer. See VPN_TRUST.md. The independent VpnSessionGate and route model implement explicit per-session review and live corroboration; AndroidVpnMonitor observes default VPN and exact eligible private IPv4 peer routes using public APIs on API33+. No live runtime activation or connection to RecoveryAuthorization yet. API29 Wi-Fi unchanged. Current native ingress rejects /32 and off-subnet peers; do not relax its Wi-Fi path. Separate VPN path must maintain native device and child endpoint verification, exact allowlist, bounded owner and closure gates; no fallback. Persistent profile and session consent are separate. Full integration and automated/physical verification pending.


## RC2 first-use lifecycle and navigation delta — source pending qualification

Foreground dashboard checks identity on IO at launch/resume and after explicit mutations. Only the Continue setup first-use choice invokes the automatic provisioning boundary; import is available beforehand. Both variant action boundaries delegate to the shared repository, whose existing service lease and process lock serialize fresh generation and explicit import. Durable nonsecret USED/DELETED history in no-backup storage distinguishes prior use from deliberate empty state, with fail-closed inconsistencies; RC1 valid records are not rewritten. Existing service startup and per-operation integrity/authorization checks remain authoritative; Home additionally disables start without a ready identity. No backup status persisted. Home/Settings/Activity; advanced identity controls moved to Settings and separate protected archive actions retained. This section supersedes earlier navigation and explicit-first-provisioning product descriptions, not historical qualification evidence.

## RC3 correction batch — 2026-12-02
RC3 supersedes prior public-only capture boundary. Main and all three existing shared activities register before installing content, and volatile ScreenshotPolicy applies FLAG_SECURE to registered windows, independent of Recovery. Ordinary navigation/configuration recreation preserves an active grant; new Main session/destruction or process restart resets it. Strong API30+ biometrics only; API29 fail closed. No persistent preference. Settings retains section scroll anchors and routes backup results to their parent. File credential export selects two distinct content documents before generating secret, verifies archive ciphertext write, credential write/readback and reauthenticates actual reread archive/all generations. No provider durability/physical independence claim.
