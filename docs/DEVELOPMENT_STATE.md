# Development state

## Snapshot
2026-11-29. Debug Wi-Fi handshake diagnostic development. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 361c2bf12bf91c47edceacf3fbd51c697ea88708; PR #20 merged after full run 46260832106, 125 application and 8 CI policy tests, 7m44s. Post-merge run 46261574268 succeeded in 15s with costly steps skipped; verify reuse logs if needed. Owner bind-only positive; no LAN recovery.

## Open work
This PR adds one bounded, foreground-only native Wi-Fi handshake diagnostic; expected 131 application tests (35 instrumented) plus 8 policy tests; full CI pending. No application traffic or real keys. See WIFI_LISTENER_DIAGNOSTIC.md.

## Decisions and risks
Native owner closes listener and child. Fresh candidate checks and cancellation are observed, not atomic; transient interface changes and blocking platform reads remain risks. Physical positive/negative ingress and timeout/stop verification required. No real LAN recovery until qualified. Keep essential CI, no administrative PRs.

## Next actions
1. Verify exact-head full CI, fix failures, merge if qualified.
2. Provide qualified debug APK to owner for physical handshake, timeout/stop and negative interface tests with route evidence.
3. Design production descriptor ownership and network-epoch revocation only after evidence; keep keys disabled.
4. Maintain compact checkpoint issue #21 each cycle.

## Maintainer action
Wait for qualified diagnostic APK before testing. No routine merge approval required.
