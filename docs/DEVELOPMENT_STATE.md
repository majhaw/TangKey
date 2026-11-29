# Development state

## Snapshot
2026-11-29. Direct development on develop; grouped physical campaigns only. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 3152820cc60ae26c1f29f71b99090a6669e83f53, exact tree 75c9bcb0d03fa477140fc86b5513311e236411ea. #25 run 46262979902 passed 131 application + 8 CI tests, 35 instrumented; post-merge 46263801502 success. Physical owner reports positive loopback, bind, handshake, idle timeout and Stop.

## Open work
Grouped physical #25 campaign (owner report, 2026-11-29): tests 1–5, 7–8 OK: external port closure after Stop, timeout and accepted connection; cancellation on background and screen lock; no eligible Wi-Fi before start; successful Wi-Fi reconnection. Every Wi-Fi-off case transitions to mobile 5G, not total network loss. Test 6 Wi-Fi-to-5G with active listener returned FAILED (stage/errno not reported); expected CANCELLED_OR_CHANGED. Root cause and old-port closure in this transition unverified. Test 9 returned NO_ELIGIBLE_WIFI on 5G: correct fail-closed startup refusal but no proof of simultaneous-interface isolation or controlled alternate ingress route. Seven conforming, one anomaly, one inconclusive. No real recovery or personal identifiers.

Develop includes debug identity/settings panels (14 new instrumented tests) and Wi-Fi failure evidence improvements: failure origin and observed revocation, preserve native errors even on revocation, report close errors on cancellation/timeout instead of masking them. Five new regression tests. Develop now also includes explicit permission UI and read-only network readiness preflight, applying settings only to a disposable disabled policy, eight new tests. Frozen milestone #26 head be623faa7d0bcb655fa50fbb274c4d8f63551385 tree 49ac15c736e11e1cd3a9cb9ec98c01852ff4baec expects 158 app (62 instrumented) + 8 CI tests; run 46266385848 in_progress. Not yet qualified. Independent develop increment adds volatile local activity history with typed status-only events, maximum 64, explicit clear, six new instrumentation tests (next develop snapshot expects 164 app, 68 instrumented + 8 CI tests). Develop additionally implements experimental encrypted backup/restore repository boundary (seven tests): fresh random independent 256-bit credential for each AES-GCM export, authenticated fixed-size versioned envelope, validates complete key pairs before pristine-only restoration, new Keystore wrapping. No UI/file exchange or rotation; no replacement/repair. KEY_LIFECYCLE.md records the reference-backed rotation/migration and backup UI design, pending implementation. Expected 171 app (75 instrumented) + 8 CI tests in later milestone. Physical FAILED root cause unknown; not a proven fix.

## Decisions and risks
5G-only refusal is not alternate-interface isolation. Never suppress errors to force passing cancellation. Total connectivity loss, exact cancellation latency and controlled alternate ingress unverified. No real recovery or disk binding. Settings CAS process-local. Group physical tests into next qualified APK campaign, no per-test requests or commits.

## Next actions
1. Verify frozen #26 full CI exact head and current main; merge if successful, reconcile develop preserving local activity history, provide qualified APK. Continue independent work on develop: explicit backup UI/file handling and rotation implementation against the proposed design in KEY_LIFECYCLE.md; local dashboard. Do not activate recovery.
2. Next APK grouped tests: active Wi-Fi-to-5G transition with status/stage/errno/origin/revocation and external old-port check after Wi-Fi restoration; if feasible total connectivity loss and controlled simultaneous-interface route test; identity/settings UI and persistence, permission denial/grant, trusted/untrusted Wi-Fi readiness.
3. Production descriptor ownership/revocation gated by evidence. Keep recovery disabled; update issue #21 per cycle.

## Maintainer action
No immediate tests required. Group next physical campaign with qualified #26 APK. If controlled alternate route unavailable, mark inconclusive.
