# Development state

## Snapshot
2026-11-29. Grouped physical campaigns. #27 merged; #26 corrections integrated on develop with archive IO. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 1b7b1870ddb8fc24682ad56872e98d43fae75854, qualified tree 4c6d4683f0139651f1d83e89703656dd1cbdee10. #27 full run 46268319262 success (185 app: 23 core, 81 instrumented; 8 CI policy tests; 11m29s). Both JDK/Netty reference Clevis/LUKS2 rotation old slot1/new slot2/fallback slot0 and offline tests passed. Keyring V1/V2 migration, full-generation encrypted backup, volatile activity history qualified in CI, not hardware/UI qualification. #26 physical report: tests 1 and 3 FAILED stage7 errno22 NATIVE revocationObserved=false, test4 not performed, 6 identity created hardware indication not observed, 11 functional denial OK but stale location UI, 12 untrusted Wi-Fi OK, 13/14 not tested, 2/5/7/8/9/10 unreported. No real recovery.

## Open work
Preserve newer develop archive IO (seven tests). #26 corrections: Wi-Fi TCP watcher registers default network callback, latches lost/default switch/blocked/ineligible events and checks Wi-Fi state before/after snapshots; native poll/accept4/peer/poll-events separate stages14–17, recheck after poll, retain native/close errors; no claim of eliminating hardware EINVAL. Observable Stop UI state. Foreground prerequisite refresh every 500ms while resumed, invalidate stale preflight and show Android release/API. Explicit Detect current Wi-Fi uses existing corroborated observation gate, local SSID/BSSID display, Add current Wi-Fi rechecks fresh profile and adds only to draft; separate explicit Save confirmation. Keystore wrapping label clarified. Eight new instrumentation tests; expected 200 app (23 core, 96 instrumented) + 8 CI tests. Not yet compiled/qualified. No backup/rotation UI or production service.

## Decisions and risks
No real recovery/disk binding/production release. Native error remains FAILED even on observed revocation; actual syscall and root cause of old EINVAL unverified. Callback and platform reads not atomic and may lag; actual hardware closure and alternate ingress unverified. Foreground refresh is bounded cadence not instant/hard deadline. Detection is last observation, not authentication; cannot add changed/unverified network, no automatic trust or logging. Separate archive/credential; no provider durability, power-loss or rollback guarantee. No destructive retirement.

## Next actions
1. Frozen #28 head dd34f7a0157dbf4a47814ceb6b63873d6256b01b tree 57bd5514fb0a0aa93f2859812dea1f270c49ef66; run 46276694745 in_progress, full exact-tree CI required. Prepared detailed protocol PHYSICAL_QUALIFICATION_28.md on develop, no execution claimed. Group next APK physical tests with exact buttons, prerequisites and expected statuses, especially Wi-Fi loss/old port and automatic location refresh/detected profile/allowlist, plus remaining #26 results if available. Alternate interface test deferred absent controlled route.
2. Continue independent backup workflow and explicit confirmation/credential lifecycle, dashboard. No actual service until ingress evidence.
3. Maintain issue #21; protected main and no per-commit CI.

## Maintainer action
No new test request until corrected qualified APK. Detailed grouped physical protocol prepared in PHYSICAL_QUALIFICATION_28.md. Existing unreported #26 results may be supplied together. No routine merge approval needed.
