# Development state

## Snapshot
2026-11-29. Direct development on develop; grouped physical campaigns only. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 3152820cc60ae26c1f29f71b99090a6669e83f53, exact tree 75c9bcb0d03fa477140fc86b5513311e236411ea. #25 run 46262979902 passed 131 application + 8 CI tests, 35 instrumented; post-merge 46263801502 success. Physical owner reports positive loopback, bind, handshake, idle timeout and Stop.

## Open work
Grouped physical #25 campaign (owner report, 2026-11-29): tests 1–5, 7–8 OK: external port closure after Stop, timeout and accepted connection; cancellation on background and screen lock; no eligible Wi-Fi before start; successful Wi-Fi reconnection. Every Wi-Fi-off case transitions to mobile 5G, not total network loss. Test 6 Wi-Fi-to-5G with active listener returned FAILED (stage/errno not reported); expected CANCELLED_OR_CHANGED. Root cause and old-port closure in this transition unverified. Test 9 returned NO_ELIGIBLE_WIFI on 5G: correct fail-closed startup refusal but no proof of simultaneous-interface isolation or controlled alternate ingress route. Seven conforming, one anomaly, one inconclusive. No real recovery or personal identifiers.

Develop includes debug identity/settings panels (14 new instrumented tests) and Wi-Fi failure evidence improvements: failure origin and observed revocation, preserve native errors even on revocation, report close errors on cancellation/timeout instead of masking them. Five new regression tests. Develop now also includes explicit permission UI and read-only network readiness preflight, applying settings only to a disposable disabled policy, eight new tests. Expected 158 app (62 instrumented) + 8 CI tests next milestone. Not compiled or qualified. Physical FAILED root cause unknown; not a proven fix.

## Decisions and risks
5G-only refusal is not alternate-interface isolation. Never suppress errors to force passing cancellation. Total connectivity loss, exact cancellation latency and controlled alternate ingress unverified. No real recovery or disk binding. Settings CAS process-local. Group physical tests into next qualified APK campaign, no per-test requests or commits.

## Next actions
1. Permission/readiness UI and disabled-mode integration implemented. Freeze one coherent milestone (identity/settings/readiness and diagnostic hardening) for full CI.
2. Next APK grouped tests: active Wi-Fi-to-5G transition with status/stage/errno/origin/revocation and external old-port check after Wi-Fi restoration; if feasible total connectivity loss and controlled simultaneous-interface route test; identity/settings UI and persistence, permission denial/grant, trusted/untrusted Wi-Fi readiness.
3. Production descriptor ownership/revocation gated by evidence. Keep recovery disabled; update issue #21 per cycle.

## Maintainer action
No immediate repeated tests required. Next physical campaign with qualified APK. If controlled alternate route unavailable, mark inconclusive.
