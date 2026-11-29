# Verification plan

Status: incremental qualification; the required build-debug CI records executed tests and reference package versions. See GitHub Actions for actual results.

| Area | Required evidence |
|---|---|
| Build | Clean Gradle build on a free standard Linux runner; labeled debug APK artifact, checksum |
| Core | Known-answer tests from reference JOSE, canonical thumbprints, ES512 signatures, ECMR round trips |
| Invalid inputs | Wrong curve, out-of-range coordinates, invalid point, infinity, private field, malformed JSON, duplicate members and oversized payload rejection |
| HTTP | Endpoint/method/error compatibility; body/header bounds, timeouts, concurrency and rate-limit tests |
| Clevis | Official Clevis encrypt/decrypt, pinned LUKS2 binding, recovered keyslot verification and offline fallback using a disposable regular file on Debian 13; actual device-mapper activation and physical boot remain separate gates |
| Key storage | Encryption, nonce handling, tamper rejection, interrupted persistence, missing keys, migration exclusions, identity persistence |
| Policy | Disabled/automatic/temporary/biometric behavior; policy races, network changes, permission loss, expiry |
| Android | Merged manifest review, instrumentation, foreground service, reboot, locked screen, Doze, Wi-Fi reconnection |
| Supply chain | Dependency integrity, vulnerability scanning, SBOM, release signing and checksum verification |
| Physical validation | Real Android device and Raspberry Pi 5/Trixie; repeat boot unlock, fallback passphrase and recovery |

Automated jobs must report missing prerequisites as a failure for required release checks, not silently skip them. Use disposable data and no production secrets. The initial debug APK validates the build chain only, not security or protocol readiness.

The debug identity qualification runs nine instrumented tests for rejection of a Direct Boot context, explicit provisioning, repository reopening, ciphertext format, non-exportable wrapping key, tamper rejection, missing record, missing alias, interrupted initialization, invalid record length and signing/recovery with persisted identity. Reopening a repository instance is not equivalent to process death, reboot or physical hardware validation. Backup and device-transfer exclusions must be checked on the final release manifest and actual devices.

Recovery policy qualification adds sixteen JVM tests for default deny and restart, trusted automatic operation, exact Wi-Fi identity, redaction, RFC 1918 subnet and peer validation, allowlist snapshots, bounded grants, expiration, grant replacement, link/permission/clock failure, in-flight revocation and emergency stop. Android real-network observation, connectivity callbacks, permission handling, biometric approval, socket binding and suspend/reboot scenarios remain open.

The Android network observation gate adds ten deterministic JVM tests covering incomplete and blocked snapshots, API-dependent identity evidence, identical callback epochs, changed handles/interfaces/addresses/SSID, failed live reads, stale callbacks, concurrent callback invalidation, close and temporary-grant revocation. These do not emulate Android Wi-Fi hardware or grant runtime permissions. API 29/31/37 physical-device callback, permission, dual Wi-Fi, VPN, roaming and foreground/background lifecycle verification remains mandatory.

The API 29 emulator also executes three network-monitor smoke tests: no authorization before start, start denied without a location grant, and terminal close. These tests deliberately leave runtime location permission ungranted and do not simulate a trusted physical Wi-Fi link.


Identity-panel action-boundary tests (six, pending next milestone CI): refresh and unconfirmed action do not initialize, unavailable state prevents provisioning, confirmed initialization preserves public identity on repeated attempts, native linkage/read failure denies provisioning, initialization failure does not retry or repair. Tests use simulated store actions and disposable generated identity material; actual confirmation UI, lifecycle changes and physical Keystore remain manual qualification gates.


Settings panel qualification (eight new instrumentation tests pending): canonical SSID/client round trip, null vs empty allowlist, invalid ports, invalid profiles, DNS/public/IPv6/duplicate client rejection, unavailable/read failure no write, failed write no retry, and actual isolated AtomicFile store compare-and-save refusing stale snapshots. UI confirmation and physical permission/service activation remain separate gates.


Five pending regression cases: Wi-Fi loss after ready, native failure during revocation preserves error, stable native failure, listener exception during Wi-Fi loss, initial snapshot exception. Native close-error paths not forced on real hardware. Group physical transition/closure and controlled alternate-route checks with next APK.


Readiness tests (eight pending) cover each missing permission, missing/unavailable settings, empty profiles, missing/unavailable identity, no verified or untrusted Wi-Fi, empty/off-link client set, successful preflight retaining disabled authorization, and unrestricted client filtering with trusted-network requirement. The physical campaign must verify explicit permission grants/denials, location setting, trusted/untrusted Wi-Fi, cancellation and disabled mode; no automatic grant in CI.


Activity journal qualification (six new instrumentation tests pending on develop): new/clear, newest-first relative time, bounded eviction, previous immutable snapshot, concurrent writes with bounded capacity, new instance starts empty. UI clear and process death remain physical checks. No persistent audit claim.


Encrypted backup boundary tests (seven pending): authenticated round trip and independent random credentials, wrong credential and header/IV/ciphertext/tag tamper, malformed size and inconsistent identity, caller credential clearing, restored public identity and same recovery result under new Keystore, wrong credential leaves pristine target and initialized target unchanged, confirmation and unavailable store denial. No public file workflow or crash/reboot/rotation qualification yet.


Rotation and migration qualification proposal: see KEY_LIFECYCLE.md. Must verify old/new default and targeted advertisements, exact exchange routing and legacy recovery after rotation, capacity rejection without deletion, atomic migration/interruption, all-generation backup and explicit retirement with retained LUKS fallback. No implementation or qualification claimed.


Eight core keyring tests pending: lossless v1 conversion, rotation preserves bytes and source, active-only default advertisement, dual signature on retained-targeted active payload, unchanged retained recovery and strict roles, capacity rejection without deletion, malformed length/version/count/scalar, duplicate generation rejection. Core CI minimum increases to 23; full reference Clevis rotation, authenticated store migration, all-generation backup, hardware and interruption gates remain open.


Six pending V2 Android repository tests: V1 read unchanged and explicit migration preserves old recovery, unconfirmed/stale rotation no write, capacity no deletion, V2 full archive restores every generation and recovery result, tampered V2 record unavailable without fallback, bad V2 archive denied before reservation. CI instrumentation count 81. Interrupted write/restore and reference Clevis migration remain separate gates.


Reference rotation gate now implemented in existing disposable fixture: original pinned JWE/LUKS1, local stdin rotation without restarting, old recovery continuity, new pinned JWE/LUKS2, fallback slot0 and offline rejection of slots1/2. Run for JDK and Netty. Host control FIFO carries only the literal rotation command, never keys. No block device, external network listener or real disk. Pending CI.


Archive IO tests (seven pending, separate develop increment): supported V1/V2 lengths, invalid sizes/versions, close on success and failure, invalid input no provider open, exact readback and close, mismatch/trailing bytes fail without retry, provider exceptions/non-progress. Fake streams do not qualify SAF provider atomicity/durability or archive authentication; restore still requires credential and validated keyring.


Owner-reported partial physical #26 campaign (2026-11-29): tests 1 and 3 failed identically during active Wi-Fi-to-5G transition and total connectivity loss: FAILED, stage 7, errno 22 (EINVAL), NATIVE, revocationObserved=false, LAN recovery disabled. Stage 7 encompasses poll/accept4 and peer validation; EINVAL can originate from poll or accept4, precise syscall and root cause unknown. Network teardown before observed policy revocation is a hypothesis, not established. Test 4 not performed (no understood controlled alternate ingress path). Test 6 identity creation OK, hardware-backing indication not observed. Test 11 correct functional denial after explicit preflight, but location services remained Enabled on screen after global location disabled until Check server readiness was pressed, UI freshness defect. Test 12 untrusted Wi-Fi OK. Tests 13/14 not tested: actual connected AP BSSID not known. Tests 2,5,7,8,9,10 not reported, do not infer success. No private identifiers or real recovery.

Next grouped physical procedure must state exact buttons, prerequisites, acceptance and non-testable criteria; use app-displayed API and verified AP identity when implemented. Do not require 5G-only or unverified route as alternate-interface isolation proof.


Eight new instrumentation tests pending: callback revocation before native, asynchronous loss with stale snapshot, accept EINVAL retains evidence during revocation, failed registration releases gate, operation labels, detected profile draft append/duplicate, changed/unavailable profile refusal, invalid/full draft refusal. Physical grouped follow-up: precise operation and closure on both Wi-Fi-loss cases, foreground auto-refresh without click, API display, actual AP detect/add/save and trusted/untrusted preflight, empty allowlist, readable wrapping status. No simulated test proves actual kernel teardown or physical callback latency.


Backup workflow tests (eight pending): canonical credential codec, no display before write and reentry, failed write no retry/clear, expiry/clear, confirmed matching export, preview without mutation and confirmed restore, changed archive/wrong credential/changed target denial, unavailable preview denial. Fake actions exercise boundaries, not actual secure UI, provider durability, offline retention or lifecycle cancellation. Repository tests cover real Keystore restore separately.


Three additional tests pending: concurrent close while write blocks clears credential and disallows late success, expiry during write denies display, actual Keystore-backed V2 store stale export rejection plus authenticated preview/full-ring restore into separate pristine namespace. Total 107 instrumentation expected in later milestone.


Secure export increment: four instrumented action tests cover bounded single-use keypad, erase/clear, stale worker rejection and attached-session cancellation. Physical checks still required: picker cancellation and return, exact snapshot, verified output, wrong/correct re-entry, screen lock/background/configuration change, expiry and blocked provider cancellation; verify no secret in recents, autofill, IME, clipboard or saved state. No UI instrumentation or CI execution claimed yet.


## Maintainer-directed credential transfer and restore UI (unqualified)
The maintainer explicitly replaced the custom hexadecimal keypad with standard copy/paste or credential-file import. Export copies only on explicit request after verified archive readback, labels clipboard content sensitive, and confirms using a masked standard Android EditText/paste action. Restore selects the encrypted archive, then accepts clipboard/keyboard or a separate content:// credential text file (64 lowercase ASCII hex characters, optional LF/CRLF). File reads bounded to 67 bytes, no persistent URI permission or secret files created by TangKey. Authenticate a public preview before explicit confirmation; re-read archive and re-enter or re-read credential file for confirmation; existing pristine-target and digest checks remain. Picker may retain only URI/public preview, not credential input. Clipboard is deliberately not automatically cleared to permit saving separately; warn user to clear it after use. Android/IME/clipboard/provider copies and plaintext key file storage are residual risks. An explicitly started restore transaction may finish after pause; stale UI suppressed, no automatic retry or repair. Two prior keypad tests replaced, two file parser tests added; 113 instrumentation / 217 application + 8 CI expected, no compilation or CI yet. Actual copy/paste, file picker, lifecycle and restore UI physical tests pending. No real recovery or rotation.


## Restore cancellation review and stable test signing (pending qualification)
Restore credential ownership now lives in a synchronized epoch gate until archive IO completes. Pause/reset/destruction can wipe queued input without waiting for the provider; stale workers cannot take a newer credential. Taken input is worker-owned and wiped in finally; provider-local bytes or an already-dispatched transaction may outlive pause. Three instrumentation tests added (116 instrumented / 220 application + 8 CI expected, not yet executed). New isolated manually dispatched main-only test signing workflow verifies a same-repository successful full exact-main-tree qualification, artifact/checksum, debug package, pinned dedicated certificate and alignment; no PR secrets, no production signing, no automatic distribution. Requires one-time maintainer provisioning of environment restricted to main and dedicated test key; no credentials created or configured. Existing #28 signer cannot be replaced in place without old signing authority; preserve installed identity, do not request uninstall. See TEST_SIGNING.md. Next: freeze milestone for full CI, review exact results, then configure test signing and qualify real upgrade/backup/restore. No active LAN recovery.


## Physical #30 results and identity management correction (2026-11-29)
Owner reports all 12 campaign items OK for stable-signed artifact 15322599084, including backup, invalid credential denial, cancellation, clipboard and file restore and persistence after reboot. Owner associates stale main-screen identity after restore with tests 8 and 9 (numbering inconsistent with their negative/cancel procedure); record UI defect separately, do not infer unexpected mutation or exact trigger, topology or independent verification. Actual stable-signed upgrade, all-generation physical restore, real disk recovery and alternate ingress remain pending. Owner requests identity delete/reset control. Debug IdentityPanel now queues background repository refresh on Activity ON_RESUME, serializes actions and defers refresh during active action, dismisses confirmation on pause. Reset experimental identity is available only for readable Ready, with scrollable active and retained fingerprints, retained count, warning and explicit acknowledgement plus permanent deletion confirmation; exact complete Ready snapshot checked under existing repository lock. Deletes wrapping alias first then fixed AtomicFile records/marker and directory, verifies pristine, no new keys, no unknown file deletion, no automatic repair for unavailable/partial states. Settings and external backup untouched. Debug only, no live recovery, no production reset. Six instrumentation tests added (122 expected; 226 application and 14 CI policy tests expected), not executed. Real physical UI refresh/reset, interrupted deletion and second signed update pending. Group next milestone with existing provenance optimization. No actual deletion by assistant.

Additional reset regression: export a two-generation ring, reset exact snapshot, restore into same now-pristine namespace and compare every generation's recovery output. Pending CI and physical testing.


## Independent backup-verification increment (2026-11-29)
Maintain frozen #31 while qualification runs. Owner requests continued useful development during CI with no routine resume interruptions. On develop, add a separate read-only Verify current identity backup mode to existing secure archive/credential picker Activity. Authenticate V1/V2 archive, compare complete active-first public generations to current Ready and re-read exact Ready after authentication, clear credential on all outcomes, no export/restore/rotation calls, no durable authorization token. Clipboard and file import use existing gates, cancellation and secure window; result describes only point-in-time match, not off-device recovery or durable storage. Existing pristine-only restore path unchanged. Two instrumentation tests added (124 expected on newer develop, 228 application + 14 CI policy tests; frozen #31 remains 122/226 +14). Future rotation must authenticate fresh current archive and compare exact snapshot under repository lock, preserve old keys, require independent restoration evidence and verified fallback; no rotation enabled yet. No new PR or CI for this independent increment. Physical verification UI and lifecycle pending.


## Prepared rotation authorization boundary (2026-11-29)
Newer develop only: add explicit debug RotationActions and AndroidIdentityStore.rotateWithVerifiedBackup. Require confirmation and operator acknowledgement of independent recovery/fallback, current exact Ready snapshot, a freshly authenticated V1/V2 archive whose active/retained generations exactly match, then existing rotate under the same reentrant repository lock. Previous non-mutating backup verification never serves as authorization. Store retains all generations and capacity checks; credential CharArray/decoded ByteArray consumed and cleared, no retry or automatic repair. No rotation UI, no service or real disk use; acknowledgement is not cryptographic proof of independent recovery. Three additional instrumentation tests (127 expected on newer develop, 231 application + 14 CI policy tests; frozen #31 unaffected) cover wrong/stale/incomplete archive, denied confirmation/acknowledgement and failure cleanup. Pending compilation and qualification in a future grouped milestone. Keep retirement separate and disabled; user physical backup report is single-generation evidence, not all-generation physical or real LUKS proof.


## Experimental rotation screen prepared on newer develop (2026-11-29)
Following user-reported independent backup/restore and automated V2/Clevis evidence, wire experimental-only rotation in existing nonexported FLAG_SECURE archive/credential Activity as a distinct mode. Authenticate selected current complete archive, reject full ring, show exact reviewed active/retained fingerprints, require explicit independent recovery/fallback acknowledgement and fresh paste/file credential. Bind confirmation to exact archive SHA256 and reviewed Ready; repository reauthenticates and rechecks under lock. Clear review on non-picker pause, acknowledgement is UI-local and cleared when rebuilt, no persisted grant; already-dispatched rotation may finish after pause. No automatic retry, retirement, live network recovery or real disk usage. After success require fresh backup of all generations. Two more instrumentation tests (129 expected on newer develop, 233 application +14 policy); #31 remains 122/226 +14. This UI is prepared but not distributed or qualified. Review security and physical scope in next grouped milestone; single-generation owner results do not qualify all-generation restore or actual LUKS recovery.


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
