# Qualification record

## Automated evidence (2026-11-29)
Counts below are actual observed executed tests, not estimates. GitHub Actions links identify the exact qualified head. Verify live status before merging and distinguish prior CI evidence from current head.

| PR | Scope | Tests | Run | Head / result |
|---|---|---:|---|---|
| #15 | Bound HTTP dispatch | 106 | [46253012286](https://github.com/majhaw/TangKey/actions/runs/46253012286) | merged |
| #17 | Persistent settings | 117 | [46254144822](https://github.com/majhaw/TangKey/actions/runs/46254144822) | merged |
| #16 | Ingress capability probe | 118 | [46255306794](https://github.com/majhaw/TangKey/actions/runs/46255306794) | merged |
| #18 | Physical diagnostic UI | 119 | [46256142590](https://github.com/majhaw/TangKey/actions/runs/46256142590) | e99afd92dab01370eb6f3875d2da613f2ea1eb87, success attempt 2; merged |
| #19 | Foreground loopback | 120 | [46256300178](https://github.com/majhaw/TangKey/actions/runs/46256300178) | d9b6ed4c57df127025a7a07df3d8fbd5e4bbf244, success; synchronized head still pending |
| #20 | Wi-Fi bind-only probe | 125 | [46256570497](https://github.com/majhaw/TangKey/actions/runs/46256570497) | 45a5e4289fd2b033a4a74d4d8f5f32f9fda4b418, success; not merged |

All listed combined qualification runs included reference Debian 13 Clevis pinned enrollment/decryption, incorrect thumbprint rejection, LUKS2 recovery/fallback, debug build, packaging and API 29 instrumentation; later runs exercised both JDK and Netty fixtures. No physical disk boot qualification implied. CI artifact retention is 3 days; recreate from verified source when expired rather than assume artifacts persist.

## Physical evidence
- Owner-reported Android API 36 arm64 device: debug diagnostic from PR #18 returned LOOPBACK_INHERITED, stage 0, errno 0. The socket device option and accepted-child inheritance worked on loopback. No LAN listener or keys. Evidence is the owner's supplied screenshot reviewed in conversation; the public repository intentionally does not include the image or detailed build identifiers. Not independently reproduced.
- API 29 x86_64 CI emulator: UNAVAILABLE stage 2 errno 1 (EPERM); expected diagnostic outcome, not a test failure. Neither result proves Wi-Fi ingress isolation.

## Incidents
- Netty JAR standalone license absent: retain pinned upstream attribution with byte-for-byte APK checks.
- Native socklen_t signedness: fixed while preserving -Werror.
- Android second instrumentation invocation DeadObjectException: combined all suites into one, require exact counts and classes.
- Intermittent Kotlin 2.4.21 plugin resolution failures: same pinned head succeeded on retry; no downgrade or waived checks.

## Remaining gates
Wi-Fi bind-only physical test, actual inbound isolation and negative tests across interfaces, native socket ownership, revocation/closure, API 31/33/34/37 permission and service qualification, Keystore/reboot/Doze, physical Raspberry Pi/LUKS boot, dependency vulnerability/SBOM and production signing/acceptance. Keep release and real LAN recovery disabled.

## Additional physical evidence — 2026-11-29
Owner-reported PR #20 diagnostic: BOUND_NOT_LISTENING, stage 0, errno 0. Device and local private IPv4 binding and kernel readback succeeded; socket closed without listening. No incoming traffic or interface isolation was tested. Evidence is the owner's text report, not independently reproduced. No private device or network identifiers retained. PR #22 continuity gate completed successfully on run 46257830428; PR #19 synchronized pre-continuity run 46257572019 succeeded. Fresh combined CI is required after integrating continuity.

PR #19 final synchronized run [46258575755](https://github.com/majhaw/TangKey/actions/runs/46258575755) passed 120 tests and continuity gate; merged ce87dcf93b90ed189cb834c67f0366b6a4dc40d4. CI optimization baseline durations and pending measurements in CI_OPTIMIZATION.md. No optimized performance claims until measured.

PR #23 [run 46259697976](https://github.com/majhaw/TangKey/actions/runs/46259697976): 120 application tests, 8 CI policy tests, both HTTP-engine Clevis/LUKS2 regressions and APK checks successful; mode full and exact tree ab1106f98368ed457e6b21239554a48f209c6eb8. Merged 2220d239cfe221c63bd0f14ec583ab7be8e65301. See CI_OPTIMIZATION.md for measured timing; selective modes pending live evidence.

PR #24 docs-only [46260611231](https://github.com/majhaw/TangKey/actions/runs/46260611231) succeeded in 8s; post-merge [46260650236](https://github.com/majhaw/TangKey/actions/runs/46260650236) reused exact docs tree in 34s. No fresh application tests claimed. #23 post-merge run cancelled by newer push; full PR qualification passed. #20 synchronized qualification pending.

PR #20 final run 46260832106 succeeded with 125 application tests plus 8 CI policy tests; merged 361c2bf12bf91c47edceacf3fbd51c697ea88708. New debug handshake diagnostic expects six additional Android tests; CI and physical positive/negative ingress pending. See WIFI_LISTENER_DIAGNOSTIC.md.

PR #25 initial run 46261917381 failed one of 35 instrumentation tests: cancellationAndTimeout compared Status to Result. Compilation succeeded; corrected assertion to compare result.status on develop, fresh milestone CI required. No waived tests. Physical ingress remains unqualified.

Next develop increment adds six identity-panel action-boundary tests (expected 41 instrumentation total); no run yet, no test success claimed. Frozen #25 run 46262979902 remains separate. Physical/UI/reboot tests still required.

PR #25 corrected run 46262979902 passed 131 application tests (35 instrumented) and 8 CI policy tests; merged 3152820cc60ae26c1f29f71b99090a6669e83f53. Physical APK artifact 15310903985, expiry 2026-12-02T12:43:23Z. No actual Wi-Fi ingress claim. Develop adds eight settings tests to the six pending identity tests (49 instrumented expected); no new CI launched.


Owner-reported physical #25 TCP diagnostic (2026-11-29): ACCEPTED_BOUND, stage 0, errno 0. Positive connection acceptance, on-link peer validation, accepted-child device and local endpoint readback, and native close return values succeeded according to the diagnostic. No independent reproduction or external closure timing, timeout, cancellation, alternate-interface rejection, or actual Tang recovery evidence. No personal network/device identifiers retained.


Owner-reported physical #25 idle listener test (2026-11-29): TIMEOUT, stage 0, errno 0, following the no-client test procedure. Expected idle expiry status observed. Exact elapsed time and independent post-expiry port closure were not measured/reported; explicit Stop, background/network-change cancellation and alternate-interface rejection remain pending. No Tang recovery or personal network identifiers.


Owner-reported physical #25 explicit Stop test (2026-11-29): CANCELLED_OR_CHANGED, stage 0, errno 0, following the manual stop procedure. Expected cancellation status observed. External verification of old port closure, cancellation latency, background and network-change cancellation, and controlled alternate-interface rejection remain pending. No Tang recovery or personal network identifiers.


Grouped physical #25 campaign (owner report, 2026-11-29): tests 1–5, 7–8 OK: external port closure after Stop, timeout and accepted connection; cancellation on background and screen lock; no eligible Wi-Fi before start; successful Wi-Fi reconnection. Every Wi-Fi-off case transitions to mobile 5G, not total network loss. Test 6 Wi-Fi-to-5G with active listener returned FAILED (stage/errno not reported); expected CANCELLED_OR_CHANGED. Root cause and old-port closure in this transition unverified. Test 9 returned NO_ELIGIBLE_WIFI on 5G: correct fail-closed startup refusal but no proof of simultaneous-interface isolation or controlled alternate ingress route. Seven conforming, one anomaly, one inconclusive. No real recovery or personal identifiers.

Diagnostic hardening adds five tests, pending next full CI. Expected 54 instrumented / 150 application / 8 CI policy tests. No new qualification claimed.


Develop adds eight readiness tests for missing prerequisites/settings/identity, empty profiles, unknown/untrusted network, empty/off-link client restrictions and successful preflight with disabled policy. Expected 62 instrumented / 158 app / 8 CI policy tests; full milestone CI pending. Physical permission, monitor callback and UI behavior remain unverified.


Frozen #26 qualifies 158 application (62 instrumentation) and 8 CI policy tests, pending. Separate develop activity history adds six instrumented tests, expected 164 application (68 instrumentation) + 8 CI tests on later milestone. No new pass claimed.


Develop encrypted backup/restore boundary adds seven instrumentation tests (pending); expected 171 app (75 instrumented) + 8 CI policy tests, including six earlier journal tests. No new execution claimed. Existing #26 snapshot unchanged. Physical file handling, interrupted restore, migration, key rotation and external credential recovery remain open.


PR #26 full run 46266385848 succeeded, exact qualified tree 49ac15c736e11e1cd3a9cb9ec98c01852ff4baec, 158 application (62 instrumentation) + 8 CI policy tests, 9m23s. Merged 01f55c21e685e543a0e17a28e09eafdd72f9568a. Qualified debug artifact 15312164493 expires 2026-12-02T13:23:30Z. No physical UI/permission or Wi-Fi transition resolution claimed. Newer develop journal and encrypted backup boundary remain unqualified (13 tests beyond #26).

Isolated keyring implementation adds eight core JVM tests (23 core expected), total expected 179 application + 8 CI policy tests including previous develop increments. No execution yet. Reference Tang tests/adv and src/keys.c confirm active-only payload and requested hidden signer added to active signers; reference Clevis rotation fixture still pending. No durable store changes in this increment.


Develop adds authenticated V2 repository migration and all-generation backup with six instrumented tests, expected 185 application (23 core, 81 instrumentation) + 8 CI tests. No new CI executed. Original #26 physical APK remains unchanged. Physical interrupted migration/restore and reference Clevis rotation tests pending.


Both-engine reference fixture expanded to cover in-process rotation with retained old Clevis JWE/LUKS keyslot 1, new pinned enrollment/keyslot 2, fallback slot 0, offline failure of both Tang slots. No new run yet; these are additional scenario assertions, not counted as unit/instrumentation tests. Next full qualification required.


Frozen #27 full qualification pending (185 application + 8 CI tests). New separate develop work adds seven archive IO tests, later expected 192 application (88 instrumented) + 8 CI tests. No new pass claimed; actual document provider behavior and credential UI pending.


Owner-reported partial physical #26 campaign (2026-11-29): tests 1 and 3 failed identically during active Wi-Fi-to-5G transition and total connectivity loss: FAILED, stage 7, errno 22 (EINVAL), NATIVE, revocationObserved=false, LAN recovery disabled. Stage 7 encompasses poll/accept4 and peer validation; EINVAL can originate from poll or accept4, precise syscall and root cause unknown. Network teardown before observed policy revocation is a hypothesis, not established. Test 4 not performed (no understood controlled alternate ingress path). Test 6 identity creation OK, hardware-backing indication not observed. Test 11 correct functional denial after explicit preflight, but location services remained Enabled on screen after global location disabled until Check server readiness was pressed, UI freshness defect. Test 12 untrusted Wi-Fi OK. Tests 13/14 not tested: actual connected AP BSSID not known. Tests 2,5,7,8,9,10 not reported, do not infer success. No private identifiers or real recovery.


#27 full run 46268319262 passed exact tree 4c6d4683f0139651f1d83e89703656dd1cbdee10, 185 app + 8 CI tests, 11m29s; both engines' rotation and offline scenarios confirmed in logs. Merged 1b7b1870ddb8fc24682ad56872e98d43fae75854. Develop network corrective increment five tests pending; no physical fix claimed.


Independent develop backup workflow increment (eight instrumented tests pending) after frozen #28. Expected later 208 application (104 instrumentation) + 8 CI tests. No new pass claimed. Actual secure dialog, document provider, lifecycle cancellation and user recovery still require qualification.


Three further backup workflow tests pending: close while provider blocks, expiry during write, actual V2 repository snapshot rejection and full-ring authenticated preview/restore. Total eleven tests beyond frozen #28, 211 app (107 instrumented) + 8 CI tests expected. No new execution claimed.


#28 full run 46276694745 passed exact tree 57bd5514fb0a0aa93f2859812dea1f270c49ef66, 200 application (23 core, 96 instrumentation) + 8 CI tests, 8m23s. Logs verify both reference engines' rotation and offline scenarios. Merged 2394ff0ca0c9b13279be4241cebb48f1626c525a; artifact 15317165218 expires 2026-12-02T15:16:39Z. Physical corrections not yet confirmed. Eleven newer backup workflow tests remain unqualified (later expected 211 app + 8 CI).


Develop secure export UI adds four instrumentation action tests (111 instrumented, 215 application + 8 CI policy tests expected); no new run or compilation. Actual provider, lifecycle, screenshot/accessibility and restore qualification pending.


## Maintainer-directed credential transfer and restore UI (unqualified)
The maintainer explicitly replaced the custom hexadecimal keypad with standard copy/paste or credential-file import. Export copies only on explicit request after verified archive readback, labels clipboard content sensitive, and confirms using a masked standard Android EditText/paste action. Restore selects the encrypted archive, then accepts clipboard/keyboard or a separate content:// credential text file (64 lowercase ASCII hex characters, optional LF/CRLF). File reads bounded to 67 bytes, no persistent URI permission or secret files created by TangKey. Authenticate a public preview before explicit confirmation; re-read archive and re-enter or re-read credential file for confirmation; existing pristine-target and digest checks remain. Picker may retain only URI/public preview, not credential input. Clipboard is deliberately not automatically cleared to permit saving separately; warn user to clear it after use. Android/IME/clipboard/provider copies and plaintext key file storage are residual risks. An explicitly started restore transaction may finish after pause; stale UI suppressed, no automatic retry or repair. Two prior keypad tests replaced, two file parser tests added; 113 instrumentation / 217 application + 8 CI expected, no compilation or CI yet. Actual copy/paste, file picker, lifecycle and restore UI physical tests pending. No real recovery or rotation.


## Owner-reported physical #28 results (2026-11-29)
All 16 numbered tests reported OK: (1) Wi-Fi to 5G cancellation, (2) old port closure, (3) total connectivity loss, (4) old port closure, (5) positive TCP and closure, (6) manual Stop and closure, (7) automatic location refresh, (8) permission enforcement, (9) AP detection, (10) draft discard, (11) saved profile persistence, (12) trusted readiness, (13) empty IPv4 restriction denial, (14) restriction removal, (15) Keystore display, (16) identity persistence after force-stop and reboot. Owner explicitly reports hardware-backed AES wrapping key. Results are owner-reported, not independently reproduced; no raw syscall, timing, private network or fingerprint data retained. Prior #26 EINVAL and stale location display did not recur in this campaign; exact original syscall/root cause not established. No actual Tang LAN recovery, simultaneous alternate-interface ingress, or LUKS boot was tested.

APK upgrade failed on Android before this campaign; owner uninstalled and installed #28 fresh. The reported persistence test applies to the new identity only, not continuity across an APK update. CI logs independently establish different debug signing certificates for #27 (job 141363242143, certificate SHA-256 6c73ed7c8c1fcb07e6b7f1d0832975ff098443f445e203ee6f1dab902868a191) and #28 (job 141389433479, certificate SHA-256 82bd26c58fa10cce74567801fb72390f958c6d77f72d331ee843c6a3789529c1). These two APKs cannot update each other under ordinary Android same-package signing rules; exact Android error and previous installed APK are not documented. Upgrade continuity remains a blocker: design stable dedicated nonproduction signing for trusted distribution, isolate signing credentials from untrusted PR jobs, preserve exact qualified code and verify certificate continuity and in-place install. No signing key created, stored, exposed or replaced in this cycle. Do not uninstall again as a workaround for an identity that must be preserved.


## Restore cancellation review and stable test signing (pending qualification)
Restore credential ownership now lives in a synchronized epoch gate until archive IO completes. Pause/reset/destruction can wipe queued input without waiting for the provider; stale workers cannot take a newer credential. Taken input is worker-owned and wiped in finally; provider-local bytes or an already-dispatched transaction may outlive pause. Three instrumentation tests added (116 instrumented / 220 application + 8 CI expected, not yet executed). New isolated manually dispatched main-only test signing workflow verifies a same-repository successful full exact-main-tree qualification, artifact/checksum, debug package, pinned dedicated certificate and alignment; no PR secrets, no production signing, no automatic distribution. Requires one-time maintainer provisioning of environment restricted to main and dedicated test key; no credentials created or configured. Existing #28 signer cannot be replaced in place without old signing authority; preserve installed identity, do not request uninstall. See TEST_SIGNING.md. Next: freeze milestone for full CI, review exact results, then configure test signing and qualify real upgrade/backup/restore. No active LAN recovery.


## #29 first CI failure and correction (2026-11-29)
Full run 46282627851, job 141408031398, failed at :android-app:compileDebugKotlin. The two Button.apply click listeners in SecureBackupActivity and SecureRestoreActivity resolved foreground to Android View.foreground (Drawable), not the Activity Boolean. Rename the lifecycle Boolean to activityResumed consistently in both screens. No dependency changes, no tests removed, no security gate weakened. Continuity, CI policy, documentation and HTTP/Clevis/LUKS2 interop steps succeeded; APK/instrumentation and exact-tree marker were skipped. Do not count 228 tests as passed. Advance existing frozen milestone #29 by this corrective commit and require fresh complete CI; no new PR or merge. Stable signing environment remains unprovisioned. Rotation UI remains gated on backup qualification.


## #29 second CI failure and correction (2026-11-29)
Run 46283383079 (job 141410409868) passed continuity/policy/docs and HTTP/Clevis/LUKS2 interop and advanced beyond Kotlin compilation; lintDebug failed with eight errors and thirteen warnings. Logs expose only first error: CredentialTransfer.kt:71 View.setImportantForContentCapture requires API 30, min API 29. Guard all four view-level assignments with SDK >= 30, retain FLAG_SECURE on both activities, explicitly disable activity content capture through ContentCaptureManager on API 29 (official API reference: https://developer.android.com/reference/android/view/contentcapture/ContentCaptureManager). No minSdk increase, lint suppression or bypass. Remaining seven lint diagnostics were not visible; correction requires fresh qualification. Add failure-only textual lint report output to existing CI build step, preserving original nonzero exit. Also emit the exact full-tree marker for full main/manual runs as required by the stable signing verifier; docs marker remains PR-only, reuse unchanged. Grant signing workflow read-only pull-requests permission for provenance lookup. No secret provisioning or signature workflow execution. Expected 220 app (116 instrumented) + 8 CI tests unchanged, not qualified. Rotation UI remains gated. Advance existing #29 with the correction and run complete CI.


## #29 qualified and merged (2026-11-29)
Third full run 46284161734, job 141412868192, exact tree 410ee1fa1eb8ff6ea4472b5cbd8a267fc3339be7, passed all required steps. Logs confirm 2 Android JVM, 23 core, 13 server, 56 policy, 10 transport, 116 instrumentation (220 application) and 8 CI policy tests, plus both engines' pinned binding, rotation and offline/fallback LUKS2 scenarios. Job logs span approximately 9m10s (16:28:04Z–16:37:14Z). APK 15320091016 expires 2026-12-02T16:37:10Z, ephemeral cert SHA256 853765cc29070e01e7a208a25471d838b505961cdf56ae26c8a40cbd1e97b0bd. PR #29 squash merged into main 21c8c4c48152b5e55ffe3dcc48369e536c4a3955; exact head and base checked before merge, returned merged true, main commit diff matches PR diff byte for byte (22 files). Direct main tree API unavailable via connector; matching diff is the evidence here, post-merge run not yet verified. No stable signing job has run, no signing secrets configured. Do not install temporary-signed #29 over #28 or uninstall to force the update. Configure dedicated test signing environment on main per TEST_SIGNING.md; then sign qualified #29 artifact, verify output and plan grouped physical backup/restore and update campaign using disposable test identity in a separate device/profile if supported. Existing #28 lacks export UI, cannot migrate to unrelated cert in place; keep it if identity needed. Actual SAF, lifecycle, clipboard/file restore and stable APK upgrade are pending. Rotation remains disabled until backup/restore physical evidence; no real LAN recovery or production release.


## Stable test signing bootstrap corrections (2026-11-29)
Maintainer reports GitHub test signing environment configured; secrets were neither accessed nor independently inspected. First run 46291112357 failed at provenance (source PR run 46284161734 has an empty pull_requests list). Verified protected main 21c8c4c48152b5e55ffe3dcc48369e536c4a3955 has exact qualified tree 410ee1fa1eb8ff6ea4472b5cbd8a267fc3339be7 and post-merge full run 46285643426 succeeded. Second signing run 46291283082, job 141435240359, successfully verified main provenance, artifact ZIP SHA-256 and APK checksum, then failed before signing at sdkmanager: command not found (exit 127). No key or certificate validation, no signed artifact. Correct the workflow to use the same SDK_ROOT and absolute SDK_MANAGER discovery as the qualified Android bootstrap, explicit pinned Java 25 setup without cache, export SDK root to subsequent steps, check the three build tools and read package/debuggable checks from the complete badging output. No security gate loosened, no new secrets needed. Prefer full qualification directly on protected main after merge; a new workflow revision changes the qualified tree, so do not reuse either old source run once main advances. Freeze the corrective milestone and require full CI, then merge/reconcile and use the new successful full main run. Actual signing and physical upgrade/backup/restore remain pending. No real disk use or production release.


## #30 qualified and merged (2026-11-29)
Full PR run 46291421249 job 141435654730 success, 7m46s (17:45:58Z–17:53:44Z), all mandatory steps including instrumentation, unit count verification, interop and exact-tree marker passed. PR #30 squash merged into protected main 0e66254f9e56face998a068e09c7f374d5615391; Git commit API confirms tree c9931b6b754326b5ceae867b451ca934b787033a, identical to qualified snapshot. Preserve newer develop draft physical campaign via non-destructive additional-parent reconciliation. Post-merge full CI [{"id":46292184158,"status":"in_progress","conclusion":null,"name":"Android bootstrap"}]; need successful full main source with exact tree before owner dispatches signing. Test signing workflow is not itself executed by ordinary qualification; PKCS12 and certificate still unverified. No owner secret changes; no production release. Previous signing runs remain failed before secret-bearing step. Do not use prior main run 46285643426 against new tree.


## First stable test APK signature verified (2026-11-29)
Owner reports local OpenSSL PKCS12 validation succeeds (SHA256 MAC, PBES2/PBKDF2/AES-256-CBC encrypted key and certificate, Base64 length 4648); replaced TEST_KEYSTORE_B64, reportedly same value. First attempt of signing run 46293254061 failed at PKCS12 DER EOF after all provenance and SDK checks. Retried only its failed job: attempt 2, job 141444236842, all steps passed including pinned certificate, alignment and artifact upload. Exact cause of initial EOF not established. Source full main run 46292184158, artifact 15322726993, tree c9931b6b754326b5ceae867b451ca934b787033a, main 0e66254f9e56face998a068e09c7f374d5615391. Signed artifact 15322599084 expires 2026-12-02T18:15:45Z. Downloaded ZIP independently: SHA256 7e69578ee8f1ff4d04678bfb089c2d16bc721638df47840c97c3826d073b2275 matches GitHub, CRCs clean, QUALIFICATION.txt matches source, APK SHA256 2fcda3067dddbe7c59f1518476b91939d245334a4de00200d0efac6e2c300111 matches SHA256SUMS.txt. CERTIFICATE.txt reports v3 verification, one RSA 3072-bit signer CN=TangKey Test Signing, certificate SHA256 5c7ea0227c3d2851dfb3d65a31ae67a76e28c4e28e1b084d4d9a877e9f2fd56f. Independent byte checks and CI certificate verification, not independent rerun of apksigner. No additional full CI or PR, no secrets accessed. Physical installation, backup/restore, second distinct stable-signed APK update and real recovery remain unverified. Preserve existing differently signed #28 identity; obtain safe disposable topology before campaign. Prepared provenance optimization remains unqualified on develop. Protect local PKCS12, Base64 and password files from shared access; no production release.


## Physical #30 results and identity management correction (2026-11-29)
Owner reports all 12 campaign items OK for stable-signed artifact 15322599084, including backup, invalid credential denial, cancellation, clipboard and file restore and persistence after reboot. Owner associates stale main-screen identity after restore with tests 8 and 9 (numbering inconsistent with their negative/cancel procedure); record UI defect separately, do not infer unexpected mutation or exact trigger, topology or independent verification. Actual stable-signed upgrade, all-generation physical restore, real disk recovery and alternate ingress remain pending. Owner requests identity delete/reset control. Debug IdentityPanel now queues background repository refresh on Activity ON_RESUME, serializes actions and defers refresh during active action, dismisses confirmation on pause. Reset experimental identity is available only for readable Ready, with scrollable active and retained fingerprints, retained count, warning and explicit acknowledgement plus permanent deletion confirmation; exact complete Ready snapshot checked under existing repository lock. Deletes wrapping alias first then fixed AtomicFile records/marker and directory, verifies pristine, no new keys, no unknown file deletion, no automatic repair for unavailable/partial states. Settings and external backup untouched. Debug only, no live recovery, no production reset. Six instrumentation tests added (122 expected; 226 application and 14 CI policy tests expected), not executed. Real physical UI refresh/reset, interrupted deletion and second signed update pending. Group next milestone with existing provenance optimization. No actual deletion by assistant.

Additional reset regression: export a two-generation ring, reset exact snapshot, restore into same now-pristine namespace and compare every generation's recovery output. Pending CI and physical testing.
