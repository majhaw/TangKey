# Physical qualification — corrective milestone #28

Status: #28 CI passed (run 46276694745, exact tree 57bd5514fb0a0aa93f2859812dea1f270c49ef66); physical campaign completed, all 16 tests reported OK by owner on a fresh installation. [Qualified APK](https://github.com/majhaw/TangKey/actions/runs/46276694745/artifacts/15317165218), expires 2026-12-02T15:16:39Z. Use this exact qualified #28 debug APK. Do not install an unqualified artifact as a validated build. No real LUKS disk binding, data deletion, production recovery or public exposure. Install over the previous debug APK. Record only sanitized statuses; keep IPs, SSID/BSSID and fingerprints locally. Existing #26 results are preserved; do not redo already confirmed tests unnecessarily.

## Preparation
Connect phone and Pi to the same private Wi-Fi, enable mobile data and precise location permission/services. On API 37+ also grant local network permission. In Network readiness, read displayed Android version/API and prerequisite states. Open Experimental identity and press Refresh identity status; existing identity must be available. Do not initialize again or clear app data. Stop any local service/diagnostic before beginning.

## N1 — Wi-Fi to mobile data transition and port closure
1. In Network capability diagnostics press Start Wi-Fi TCP test, wait for Test endpoint, privately note IP/port. Do not connect yet.
2. Within a few seconds disable Wi-Fi in Android quick settings, leave mobile data enabled. Close quick settings and wait for report.
3. Expected Wi-Fi TCP status: CANCELLED_OR_CHANGED; Stage: 0; errno: 0; LAN recovery: disabled. FAILED is an anomaly, record stage/errno, Failure origin, Native operation and Revocation observed. TIMEOUT or ACCEPTED_BOUND is not cancellation success.
4. Re-enable Wi-Fi, confirm phone has same IP and Pi still has route. Without restarting diagnostic, run on Pi: nc -vz -w 3 PHONE_IP PORT (substitute old endpoint). Connection refused = closure pass; connected = fail; timeout/no route/changed IP = inconclusive. Record cancellation and closure separately.

## N2 — Total connectivity loss and port closure
Repeat N1, but after endpoint appears activate airplane mode and verify both Wi-Fi and cellular are disabled (Android can retain Wi-Fi in airplane mode). Expected same cancellation. Disable airplane mode, restore original Wi-Fi, check old port as in N1. If Ethernet/other connectivity remains active mark total loss not testable. Record all failure fields if shown.

## N3 — Positive TCP and manual Stop regression
With same Wi-Fi, press Start Wi-Fi TCP test, note endpoint, run nc -vz -w 3 PHONE_IP PORT from Pi once before 30 seconds. Expected ACCEPTED_BOUND, Stage 0 errno 0, endpoint disappears. Second attempt to old port expected refused. Then start new diagnostic, wait endpoint and press Stop Wi-Fi TCP test; expected CANCELLED_OR_CHANGED Stage 0 errno 0, old port refused. Do not connect during Stop test. If no route or changed IP, closure inconclusive.

## U1 — Foreground location refresh
1. In Network readiness ensure Precise location: Granted, Location services: Enabled, API line visible.
2. Disable global Android location in quick settings, return to TangKey WITHOUT pressing Check server readiness. Wait up to 3 seconds while app visible.
3. Expected Location services: Disabled while Precise location: Granted; prior preflight cleared if present. If stale Enabled remains, fail UI refresh (report separately).
4. Press Check server readiness, expected Last preflight: MISSING_PERMISSIONS. Restore location via Open location settings, return without pressing Check; expected Enabled within a few seconds. If Android blocks the control, mark not testable. On API <37 local network permission is not required by this preflight; API >=37 requires it.

## U2 — Detect actual AP without external app
1. Keep permissions/location enabled, phone connected to Wi-Fi. In Experimental server settings press Refresh settings (discard edits), note existing saved values privately.
2. Press Detect current Wi-Fi. Expected Current Wi-Fi access point shows SSID and BSSID (AP address, not phone MAC). No verified Wi-Fi message = detection failed under these prerequisites; do not enter a guessed BSSID.
3. Press Add current Wi-Fi to trusted profiles. Expected profile line appears, message Profile in draft only. Use Save settings and confirm. No automatic save. Press Refresh settings (discard edits) before saving: draft-only change must disappear if not already present.
4. Detect again, add, verify port and client policy preserved; press Save settings and then Save. Expected Preferences saved. Recovery remains disabled. Refresh settings and verify actual profile remains. If profile was already saved, duplicate addition must not duplicate the line; discard test is not applicable. Record detection, draft-only behavior and persistence separately.

## U3 — Trusted/untrusted readiness and client restriction
1. After U2, ensure Restrict client IPv4 addresses unchecked; Save settings / Save if changed. Ensure current SSID/BSSID still matches saved profile. In Network readiness press Check server readiness, wait without leaving app. Expected Last preflight: PREFLIGHT_PASSED_DISABLED. NO_VERIFIED_WIFI is a detection issue; UNTRUSTED_WIFI with confirmed exact AP is a match failure. Other statuses report as shown.
2. Back in Experimental server settings, check Restrict client IPv4 addresses, keep Allowed client IPv4 addresses completely empty. Save settings / Save; Check server readiness. Expected NO_ELIGIBLE_CLIENT. PREFLIGHT_PASSED_DISABLED is fail.
3. Uncheck restriction, Save settings / Save, recheck expected PREFLIGHT_PASSED_DISABLED. Restore any original preferences as needed. No active server or actual connection filter is tested by preflight.
4. Untrusted Wi-Fi already passed in #26; repeat only if useful: temporarily save one fictitious profile 10:22:33:44:55 TangKey-Test with restriction off, Check server readiness -> UNTRUSTED_WIFI; restore actual profile and save.

## U4 — Keystore and identity persistence
In Experimental identity press Refresh identity status. Expected Identity available (last local check), Android Keystore protection, one AES wrapping key message (hardware-backed or hardware backing not reported), two distinct existing public thumbprints. The second hardware message is not a failure. No need to create keys. Compare fingerprints privately before/after force-stop and phone reboot if #26 persistence was not reported. No change expected. No screenshots or private data required.

## Existing #26 outcomes
Unreported tests 2,5,7,8,9,10 remain unreported unless owner supplies evidence. Creation cancellation is non-testable once identity initialized; never clear data. Alternate ingress is deferred: it requires simultaneous verified alternate route into phone, not disabling Wi-Fi or exposing a public port. No new topology required from owner.

## Reporting
Report N1 cancellation/closure, N2 cancellation/closure, N3 positive/Stop/closure, U1 auto-refresh/preflight, U2 detection/draft/persistence, U3 trusted/empty-list/restoration, U4 Keystore/identity persistence separately as OK/FAIL/INCONCLUSIVE/NOT TESTED. Include sanitized error fields only. If one step blocks subsequent checks mark those not tested; report grouped results once. No failure should be hidden by retrying until a pass.


## Owner-reported physical #28 results (2026-11-29)
All 16 numbered tests reported OK: (1) Wi-Fi to 5G cancellation, (2) old port closure, (3) total connectivity loss, (4) old port closure, (5) positive TCP and closure, (6) manual Stop and closure, (7) automatic location refresh, (8) permission enforcement, (9) AP detection, (10) draft discard, (11) saved profile persistence, (12) trusted readiness, (13) empty IPv4 restriction denial, (14) restriction removal, (15) Keystore display, (16) identity persistence after force-stop and reboot. Owner explicitly reports hardware-backed AES wrapping key. Results are owner-reported, not independently reproduced; no raw syscall, timing, private network or fingerprint data retained. Prior #26 EINVAL and stale location display did not recur in this campaign; exact original syscall/root cause not established. No actual Tang LAN recovery, simultaneous alternate-interface ingress, or LUKS boot was tested.

APK upgrade failed on Android before this campaign; owner uninstalled and installed #28 fresh. The reported persistence test applies to the new identity only, not continuity across an APK update. CI logs independently establish different debug signing certificates for #27 (job 141363242143, certificate SHA-256 6c73ed7c8c1fcb07e6b7f1d0832975ff098443f445e203ee6f1dab902868a191) and #28 (job 141389433479, certificate SHA-256 82bd26c58fa10cce74567801fb72390f958c6d77f72d331ee843c6a3789529c1). These two APKs cannot update each other under ordinary Android same-package signing rules; exact Android error and previous installed APK are not documented. Upgrade continuity remains a blocker: design stable dedicated nonproduction signing for trusted distribution, isolate signing credentials from untrusted PR jobs, preserve exact qualified code and verify certificate continuity and in-place install. No signing key created, stored, exposed or replaced in this cycle. Do not uninstall again as a workaround for an identity that must be preserved.
