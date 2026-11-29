# Development state

## Snapshot
2026-11-29. Snapshot for PR #19 after continuity PR #22 merged. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21) and verify live refs and CI before acting.

## Verified baseline
main 1703a8cb57688203e8c1be4205fde6614e658ed8, PR #22 merged after successful run 46257830428. PR #18 baseline 119 executed tests; continuity gate now integrated. Post-merge main CI must be checked separately.

## Open work
- PR #19 foreground service: run 46257572019 succeeded on head 5f6d2f1c58c75bfe363843b7c3b6162fdc9953d2; 120 tests on prior run 46256300178. This synchronization incorporates the continuity gate and requires fresh combined CI. Service is debug-only, dummy loopback, non-sticky, no keys or LAN.
- PR #20 Wi-Fi bind-only diagnostic: run 46256570497 passed 125 tests on head 45a5e4289fd2b033a4a74d4d8f5f32f9fda4b418. Owner physical test positive. Synchronize after #19; fresh full CI required.

## Decisions and risks
Owner-reported Wi-Fi bind-only status BOUND_NOT_LISTENING, stage 0, errno 0, 2026-11-29. Native device binding, private IPv4 bind and kernel readback succeeded. No listen or traffic; not evidence of incoming-interface filtering. Prior API 36 arm64 loopback positive; API 29 emulator EPERM. No LAN recovery or real key use. Android service/permission qualification, real ingress negative tests, socket ownership and closure remain mandatory. See DECISIONS.md and QUALIFICATION.md.

## Next actions
1. Check current heads, base and required CI; merge #19 only on successful exact synchronized head.
2. Reconcile #20 with latest main and continuity documents, qualify and merge.
3. Design a time-bounded, user-initiated dummy LAN listener and real positive/negative ingress and revocation tests; no Tang or keys. Keep production disabled.
4. Update snapshot per PR and live issue #21 before every cycle ends.

## Maintainer action
No action now. Physical Wi-Fi bind test completed; future dummy listener test only after CI-qualified APK. No individual merge approval needed.
