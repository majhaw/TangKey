# Roadmap

Status labels distinguish merged experimental components from production qualification.

- [x] Merge baseline specifications and documentation.
- [x] Qualify the debug Android/Kotlin/Gradle toolchain on free standard GitHub Actions.
- [x] Implement and qualify the experimental P-521 / ES512 / ECMR core against reference tools; production provider review remains open.
- [x] Implement bounded Tang HTTP protocol and host Clevis/LUKS2 fixture; JDK and Netty interoperability qualified.
- [x] Implement experimental Android Keystore identity storage, fail-closed network authorization, session binding, lifecycle and persistent settings.
- [x] Qualify native loopback device binding diagnostic and debug reporting; physical loopback positive on API 36 arm64, API 29 emulator unavailable.
- [x] Integrate experimental foreground service loopback test (#19, 120 tests passed; recent Android permission/lifecycle gates still open).
- [x] CI optimization #23 merged; docs-only and exact-tree docs reuse validated live (8s / 34s). Full functional reuse confirmed in 15s.
- [x] Qualify Wi-Fi device/address bind-only diagnostic (#20 merged, 125 tests and positive physical result).
- [x] Positive physical bounded Wi-Fi TCP handshake (#25 merged after 139 tests; owner reports ACCEPTED_BOUND stage 0 errno 0).
- [x] Observe physical idle timeout (#25 owner reports TIMEOUT stage 0 errno 0; exact duration and external closure not independently measured).
- [x] Observe physical manual Stop cancellation (#25 owner reports CANCELLED_OR_CHANGED stage 0 errno 0; external closure and latency not independently measured).
- [x] Grouped #25 physical campaign: external closure after Stop/timeout/accept, background/lock cancellation, refusal without Wi-Fi and successful reconnection.
- [ ] Investigate active Wi-Fi-to-5G transition FAILED (diagnostic hardening qualified in #26; physical root cause pending). Total loss and controlled alternate-interface isolation unverified; then production ingress ownership/revocation and real protocol integration.
- [x] Qualify debug identity status/provisioning action boundary (#26 automated tests; UI/persistence on hardware pending).
- [x] Qualify local server settings action boundary (#26 automated tests; physical UI/persistence pending).
- [x] Qualify debug permissions and network readiness evaluator (#26 automated tests; physical permission and callback behavior pending).
- [ ] Complete grouped #26 physical campaign including Wi-Fi-to-5G, identity/settings and permission/readiness checks.
- [ ] Qualify volatile local activity history (implemented separately on develop, six tests pending).
- [ ] Qualify encrypted single-identity backup/restore repository boundary (develop, seven tests pending); design explicit file/credential handling and versioned rotation before enabling UI (proposal in KEY_LIFECYCLE.md).
- [x] Qualify isolated four-generation keyring and retained recovery / targeted advertisement (#27 CI).
- [x] Qualify authenticated V1-to-V2 keyring rotation and all-generation backup/restore (#27 CI; interruption/hardware pending).
- [x] Qualify reference Clevis/LUKS2 rotation continuity for both engines (#27 CI).
- [x] Qualify encrypted archive IO boundary and retained fingerprint display (#28 automated tests; actual provider pending).
- [ ] Implement explicit rotation/export UI and retirement gates after qualification.
- [ ] Implement production service, notifications, optional biometric approval, encrypted export/import UI and English UI.
- [ ] Qualify security, dependency provenance, SBOM, release packaging and hardware behavior.
- [ ] Validate physical Android and Raspberry Pi 5 / Trixie, actual LUKS boot and fallback.
- [ ] Isolated production signing and release only after acceptance and explicit approval.

No root, paid services or unqualified LAN recovery. See DEVELOPMENT_STATE.md and live issue #21 for current state; do not equate completed experimental tasks with release readiness.

- [x] Investigate physical #26 stage 7 EINVAL and verify closure/revocation in #28 owner campaign; original syscall/root cause remains unknown.
- [ ] Improve foreground readiness status refresh, display Android API level and verified current AP identity locally; explicit trust selection, never automatic enrollment. Clarify hardware-backing indication.

- [x] Qualify callback-assisted TCP revocation, precise native operations and Wi-Fi draft action boundary (#28 automated tests).
- [x] Confirm #28 physical corrections and readiness/closure via PHYSICAL_QUALIFICATION_28.md (16/16 owner-reported on fresh installation).

- [x] Qualify backup workflow/action boundary (#29 automated CI); actual physical backup and restore remain pending.

- [x] Implement debug secure export and authenticated restore screens, pass #29 build/lint and action tests. Physical provider/lifecycle campaign pending.


## Maintainer-directed credential transfer and restore UI (unqualified)
The maintainer explicitly replaced the custom hexadecimal keypad with standard copy/paste or credential-file import. Export copies only on explicit request after verified archive readback, labels clipboard content sensitive, and confirms using a masked standard Android EditText/paste action. Restore selects the encrypted archive, then accepts clipboard/keyboard or a separate content:// credential text file (64 lowercase ASCII hex characters, optional LF/CRLF). File reads bounded to 67 bytes, no persistent URI permission or secret files created by TangKey. Authenticate a public preview before explicit confirmation; re-read archive and re-enter or re-read credential file for confirmation; existing pristine-target and digest checks remain. Picker may retain only URI/public preview, not credential input. Clipboard is deliberately not automatically cleared to permit saving separately; warn user to clear it after use. Android/IME/clipboard/provider copies and plaintext key file storage are residual risks. An explicitly started restore transaction may finish after pause; stale UI suppressed, no automatic retry or repair. Two prior keypad tests replaced, two file parser tests added; 113 instrumentation / 217 application + 8 CI expected, no compilation or CI yet. Actual copy/paste, file picker, lifecycle and restore UI physical tests pending. No real recovery or rotation.

- [ ] Resolve debug APK signature continuity with isolated trusted nonproduction signing and verify actual in-place update without identity loss. #27 and #28 CI certificates differ; see QUALIFICATION.md.

- [x] Qualify restore queued-credential cancellation action tests (#29 CI).
- [ ] Execute isolated test signing workflow after maintainer provisioning, validate certificate and physical upgrade; see TEST_SIGNING.md.


## First stable test APK signature verified (2026-11-29)
Owner reports local OpenSSL PKCS12 validation succeeds (SHA256 MAC, PBES2/PBKDF2/AES-256-CBC encrypted key and certificate, Base64 length 4648); replaced TEST_KEYSTORE_B64, reportedly same value. First attempt of signing run 46293254061 failed at PKCS12 DER EOF after all provenance and SDK checks. Retried only its failed job: attempt 2, job 141444236842, all steps passed including pinned certificate, alignment and artifact upload. Exact cause of initial EOF not established. Source full main run 46292184158, artifact 15322726993, tree c9931b6b754326b5ceae867b451ca934b787033a, main 0e66254f9e56face998a068e09c7f374d5615391. Signed artifact 15322599084 expires 2026-12-02T18:15:45Z. Downloaded ZIP independently: SHA256 7e69578ee8f1ff4d04678bfb089c2d16bc721638df47840c97c3826d073b2275 matches GitHub, CRCs clean, QUALIFICATION.txt matches source, APK SHA256 2fcda3067dddbe7c59f1518476b91939d245334a4de00200d0efac6e2c300111 matches SHA256SUMS.txt. CERTIFICATE.txt reports v3 verification, one RSA 3072-bit signer CN=TangKey Test Signing, certificate SHA256 5c7ea0227c3d2851dfb3d65a31ae67a76e28c4e28e1b084d4d9a877e9f2fd56f. Independent byte checks and CI certificate verification, not independent rerun of apksigner. No additional full CI or PR, no secrets accessed. Physical installation, backup/restore, second distinct stable-signed APK update and real recovery remain unverified. Preserve existing differently signed #28 identity; obtain safe disposable topology before campaign. Prepared provenance optimization remains unqualified on develop. Protect local PKCS12, Base64 and password files from shared access; no production release.


## Physical #30 results and identity management correction (2026-11-29)
Owner reports all 12 campaign items OK for stable-signed artifact 15322599084, including backup, invalid credential denial, cancellation, clipboard and file restore and persistence after reboot. Owner associates stale main-screen identity after restore with tests 8 and 9 (numbering inconsistent with their negative/cancel procedure); record UI defect separately, do not infer unexpected mutation or exact trigger, topology or independent verification. Actual stable-signed upgrade, all-generation physical restore, real disk recovery and alternate ingress remain pending. Owner requests identity delete/reset control. Debug IdentityPanel now queues background repository refresh on Activity ON_RESUME, serializes actions and defers refresh during active action, dismisses confirmation on pause. Reset experimental identity is available only for readable Ready, with scrollable active and retained fingerprints, retained count, warning and explicit acknowledgement plus permanent deletion confirmation; exact complete Ready snapshot checked under existing repository lock. Deletes wrapping alias first then fixed AtomicFile records/marker and directory, verifies pristine, no new keys, no unknown file deletion, no automatic repair for unavailable/partial states. Settings and external backup untouched. Debug only, no live recovery, no production reset. Six instrumentation tests added (122 expected; 226 application and 14 CI policy tests expected), not executed. Real physical UI refresh/reset, interrupted deletion and second signed update pending. Group next milestone with existing provenance optimization. No actual deletion by assistant.

Additional reset regression: export a two-generation ring, reset exact snapshot, restore into same now-pristine namespace and compare every generation's recovery output. Pending CI and physical testing.


## Independent backup-verification increment (2026-11-29)
Maintain frozen #31 while qualification runs. Owner requests continued useful development during CI with no routine resume interruptions. On develop, add a separate read-only Verify current identity backup mode to existing secure archive/credential picker Activity. Authenticate V1/V2 archive, compare complete active-first public generations to current Ready and re-read exact Ready after authentication, clear credential on all outcomes, no export/restore/rotation calls, no durable authorization token. Clipboard and file import use existing gates, cancellation and secure window; result describes only point-in-time match, not off-device recovery or durable storage. Existing pristine-only restore path unchanged. Two instrumentation tests added (124 expected on newer develop, 228 application + 14 CI policy tests; frozen #31 remains 122/226 +14). Future rotation must authenticate fresh current archive and compare exact snapshot under repository lock, preserve old keys, require independent restoration evidence and verified fallback; no rotation enabled yet. No new PR or CI for this independent increment. Physical verification UI and lifecycle pending.


## Experimental rotation screen prepared on newer develop (2026-11-29)
Following user-reported independent backup/restore and automated V2/Clevis evidence, wire experimental-only rotation in existing nonexported FLAG_SECURE archive/credential Activity as a distinct mode. Authenticate selected current complete archive, reject full ring, show exact reviewed active/retained fingerprints, require explicit independent recovery/fallback acknowledgement and fresh paste/file credential. Bind confirmation to exact archive SHA256 and reviewed Ready; repository reauthenticates and rechecks under lock. Clear review on non-picker pause, acknowledgement is UI-local and cleared when rebuilt, no persisted grant; already-dispatched rotation may finish after pause. No automatic retry, retirement, live network recovery or real disk usage. After success require fresh backup of all generations. Two more instrumentation tests (129 expected on newer develop, 233 application +14 policy); #31 remains 122/226 +14. This UI is prepared but not distributed or qualified. Review security and physical scope in next grouped milestone; single-generation owner results do not qualify all-generation restore or actual LUKS recovery.


## Maintainer-approved accelerated delivery strategy (2026-11-29)
Target at most two intermediate physical APK campaigns: 0.8 complete functionality (identity lifecycle, actual bounded Android Tang service and interface isolation, authorization modes, foreground/locked-screen/boot and optional discovery, automatic test signing/versioning), 0.9 release candidate (group corrections, release variant, security/provider review, SBOM/dependencies, user documentation, Android/Pi 5 Trixie disposable LUKS2 boot/fallback), then 1.0.0 only after all acceptance gates and explicit production signing/publication approval. These are targets, not a cap overriding security or correctness. Defer separate #31 physical campaign to 0.8. Batch coherent implementation on develop, no separate qualification solely for small corrections, maintain exact protected-main qualification, no actual disk changes without safe test conditions. Owner explicitly approves automatic nonproduction signing; retain environment/secret scope, no production credentials. New automatic workflow listens only to completed successful main-push bootstrap, validates triggering repo/workflow/current commit, resolves full main proof or exact original PR proof for reuse, skips docs-only, verifies again before isolated secret-bearing signing. No new compile, manual fallback retained. Trust-boundary changes may still require one full post-merge run. No change to GitHub environment or secrets. Four new policy tests (18 expected), not executed; integration to qualify in 0.8, not a standalone PR. No physical or new CI result claimed.


## 0.8 full qualification and initial release audit (2026-11-29)
PR #32 run 46309191259 job 141491454944 succeeded 11m26s, full exact tree 83ce5a62d8c84fa215a5f177f489eb0aa39f7029, 247 app (2 Android JVM,24 core,13 server,58 policy,13 transport,137 instrumentation) +18 CI policy tests. JDK and Netty reference Clevis LUKS2 pinned binding, rotation and offline fallback passed. Source artifact 15329871335, ZIP sha256 cd8b442431e447297f8188616f036fcdc09cfa9b0266c688ff35c7538e06de30. Squash merged main a6ae43c0109f99cf89cc21da96c7b3cec3b416db, same exact tree and single parent b112f92d321247836ee0cf081048a4648688dc9c. Non-destructive develop merge 15a893b72e995f6f53963e89c51c9f510cf120ae retains physical/0.9 documents. Main postmerge run 46310420264 in progress; automatic signing pending, no new artifact distributed. Independent 0.9 work: strict packaged release manifest and backup rules audit with six negative/positive synthetic tests, not yet executed or connected to CI. Release placeholder remains unchanged until reviewed source separation. No production signing, actual LUKS operation or physical outcome claimed.


## 0.8 consolidated physical campaign — 2026-11-30

Maintainer reports 14 OK, 2 FAIL, 1 NOT RUN, including partial/reserved passes; see PHYSICAL_08_CAMPAIGN.md for all 17 cases and limitations. Automatic, temporary and biometric stability and rejected startup remain blocking; Clevis interoperability reported successful after configuration. Revocation substeps 7/8 and DNS-SD not performed; independent restoration/durability, separate API29 boot and actual Pi LUKS2 boot/fallback not established. Credential re-presentation deficient in rotation/retirement/restore; existing archive reauthentication is not an explicit fresh presentation. Physical causes remain unconfirmed. No production approval.


### Approved 0.9 to 1.0 sequence

1. Stabilize foreground startup, explicit refusal reasons, native owner/closure, automatic and bounded grants, credential confirmations; regression tests without relaxing network evidence or fail-closed behavior.
2. Complete professional Compose Material 3 Home / Keys / Settings / Activity navigation before 0.9 RC, dark anthracite and mint accent, coherent light theme, accessibility, actual service state, secure identity screens. Mandatory Wi-Fi restrictions are not toggles.
3. Finish onboarding, configurable 1s–15min grants, real monotonic countdown, scoped discovery, sanitized local diagnostics and request counters, pinned Clevis copying, notification stop.
4. Promote reviewed product sources to release, isolate debug diagnostics, audit packaged manifest, dependencies/SBOM/provider, documentation and backup-based migration between package IDs.
5. One grouped exact-tree milestone qualification and nonproduction signed 0.9 RC physical campaign; repeat all applicable 0.8 cases, missing substeps, stability and disposable Pi 5/Trixie LUKS2 boot/fallback. No real disk use.
6. Residual corrections and final regression; production signing/publication only with explicit approval. No planned 1.0 UI redesign.


### Service lifetime and refusal reasons (2026-11-30, develop only)

Main-thread completion now waits for both worker cleanup and Android onDestroy before exposing STOPPED/FAILED; duplicate starts do not renew a grant and a stop command cancels immediately but allows foreground cleanup. A worker finishing after external destruction does not call stopSelf on a successor. Explicit sanitized terminal reasons cover missing configuration/identity, permissions, notifications, invalid duration, grant refusal, listener and uncertain closure. Native result stage/errno (or unknown) is exposed without endpoint/credential/exception data. Temporary end currently groups expiry and revocation; precise separation remains pending. Native ownership and lease rules unchanged.

API29 opted-in boot now attempts ordinary startService with the existing restart reminder fallback on synchronous denial, avoiding a mandatory foreground-promotion timeout on early refusal. Android background service limits may deny automatic boot start; physical API29 coverage is required and this availability tradeoff must be reviewed. All socket work remains after successful foreground promotion. References: https://developer.android.com/about/versions/oreo/background ; https://developer.android.com/develop/background-work/services ; https://developer.android.com/develop/background-work/services/fgs/troubleshooting.

ListenerOpeningRevoked distinguishes a stale binding before opening, or stale binding after native result zero and confirmed close, from hard/unknown native failure. Lifecycle rechecks the stale capability and waits; temporary grants remain revoked. Three JVM regressions and one actual Android invalid-duration repeated-start refusal test added, not run here. No change to WifiObservationGate epoch semantics or socket reuse options yet. Physical root cause not established. No routine CI, PR or signing. Next: execute available JVM/CI tests, review redundant observation events against hidden transitions, native rebind, precise grant reasons and actual UI/lifecycle tests.


### Stability closeout and first 0.9 dashboard increment (2026-11-30, develop)

Native health/revocation race: after a failed health check, require confirmed closure and recheck the original binding; a clean revoked binding can wait, an unchanged capability or hard native result is terminal even if the network changed. No owner/lease exception. Two JVM regression methods added. Host rebind test repeated on exact Git blob 7e4fa4ecea9747fcabf0018e19983afc05dea949, 2/2 passed locally. No Android SDK/Gradle, JNI or physical qualification.

Implement shared dark/light Material 3 theme inspired by maintainer's reference, four bottom destinations Home/Keys/Settings/Activity, rounded cards, live service status, emergency stop visible across tabs, actual endpoint and identity indication, mode confirmation, advisory monotonic deadline (one JVM regression), configurable 1–900s duration persisted for future grants, optional DNS-SD off per new Home composition, explicit boot and notification options, existing settings and permission actions, protected backup/rotation/retirement/restore activities unchanged, local bounded sanitized terminal reason journal with clipboard export, debug qualification controls collapsed on Activity. Correct diagnostic-only LAN-disabled wording. No fabricated network data. No new dependency. Release remains explicitly unavailable pending source promotion. Tab switching disposes local draft UI/confirmation; only explicitly dispatched transactions may complete; existing repository locks remain authoritative. No product runtime started by setup.

Partial implementation, not yet UI acceptance: first-use guidance not a complete assistant; request counters, actual network profile display, biometric grant handoff to initial network, secure native-screen styling, release separation and real UI tests remain. Deadline/biometric indication is display metadata, not a new authority. API29 background boot availability remains unverified. Full security and physical gates unchanged. No new CI/PR/APK or production signature.


### First-use guide (develop; fifth snapshot unchanged)
Replace the passive bottom-of-Home setup card with a visible Setup guide entry beside Recovery overview. An explicit scrollable dialog guides identity, complete encrypted backup/independent restore, Android permissions/notifications, trusted access point/client settings and disabled readiness check/fallback. Each actionable step routes to the existing protected workflow or tab; no automatic initialization, mutation, grant, monitor registration or listener. Fresh read-only identity/settings/prerequisite snapshot on opening/refresh; clear on pause and close; no saved backup-completion claim. Extend the existing dashboard navigation instrumentation to open and close the guide and verify no listener starts; no additional test method. No UI acceptance claim before CI and physical review.


### 0.9 automated milestone and remaining gates
Eighth PR #33 full CI succeeds, 146/146 API29 instrumentation, both variants and full release packaging audit. Physical stability, actual signed test distribution and OpenSSL patch remain open. Latest develop adds AAR native attribution and explicit pinned LUKS2 binding template; full qualification pending. See REQUIREMENTS_TRACEABILITY.md for exact eighth-run baseline, per-requirement evidence and remaining checks. No phase 6 start or production authorization.


### Maintainer decision — continue 0.9 qualification with OpenSSL 4.1.0 (2026-11-30)

The maintainer explicitly instructs continued development and qualification using the existing official pinned OpenSSL 4.1.0, followed by migration to 4.1.1 when officially available. This supersedes the previous scheduling decision to hold the next automated qualification until the upstream patch. Preserve current archive verification, build pins, security tests, reviewed scope, fail-closed controls and all residual-risk findings. No assertion that 4.1.0 is vulnerability-free or that preliminary interface review is a complete reachability proof. This decision authorizes continued testing, not production signing/publication or a blanket waiver of security acceptance criteria. Requalify the current develop tree with the pending graphics AAR attribution and FR-104 command-template regressions using the existing milestone PR #33; record exact head/base/tree and actual results. Evaluate any controlled physical candidate and remaining security gates against the actual qualified evidence before distribution. Migrate to the official 4.1.1 archive after publication and verification of its integrity and compatibility, and repeat applicable full qualification; do not inherit the 4.1.0 evidence as proof of patched binaries. No version or runtime change in this documentation increment.
