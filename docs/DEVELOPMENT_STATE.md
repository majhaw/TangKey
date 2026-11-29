# Development state

## Snapshot
2026-11-29. This committed snapshot records the last verified state at authoring, not a live CI dashboard. Always read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21) and verify current GitHub refs and run conclusions before any action. Issue #21 remains open and is updated at the end of every cycle, including CI-only cycles.

## Verified baseline
main b8164c31d22cc312bbba4b9c100871d6a18adbd7, PR #18 merged after run 46256142590 attempt 2, 119 tests successful (15 core, 13 server, 56 policy, 10 transport, 2 Android unit, 23 instrumentation). Host JDK/Netty Debian 13 Clevis/LUKS2 regressions, four-ABI debug build, signature and notices passed. Post-merge CI must be checked separately. No production server/release. See QUALIFICATION.md for evidence.

## Open work
- PR #19 foreground loopback service: previously 120 tests passed, run 46256300178, head d9b6ed4c57df127025a7a07df3d8fbd5e4bbf244. Synchronized head 5f6d2f1c58c75bfe363843b7c3b6162fdc9953d2 requires fresh CI; do not merge on previous SHA alone.
- PR #20 bind-only Wi-Fi diagnostic: 125 tests passed, run 46256570497, head 45a5e4289fd2b033a4a74d4d8f5f32f9fda4b418. Depends on #19; re-sync and qualify exact head on updated main.
- This continuity PR: establishes mandatory snapshot and checkpoint and adds a check to the existing build-debug CI. CI and merge pending at authoring.

## Decisions and risks
Maintainer authorized autonomous reviewed PR merges; production release still requires explicit approval. No Work handoff proposals. See AGENTS.md and DECISIONS.md. Physical owner loopback test positive on Android 16/API 36 arm64; API 29 emulator SO_BINDTODEVICE returns EPERM, a valid unsupported diagnostic. Actual Wi-Fi ingress, Android 31+ service starts/33+ notifications, Android 37 local network permissions and physical reboot/locked-screen behavior remain unqualified. No LAN recovery. The public repo does not contain the owner's screenshot, device build fingerprint or network identifiers.

## Next actions
1. Inspect live issue and current PR/CI state; resolve failures without bypassing checks.
2. Qualify and merge #19 and #20 in dependency order, incorporating continuity files/check and a fresh snapshot if continuity PR merges first. Synchronize all open PRs against latest main; no force pushes.
3. Provide a CI-qualified #20 debug APK with checksum for the owner's explicit Wi-Fi bind-only test. BOUND_NOT_LISTENING is not proof of inbound isolation.
4. Design a separately bounded dummy LAN listener, test allowed and disallowed ingress and revocation before real Tang/Keystore integration.
5. Update this snapshot in every PR, record relevant decisions and evidence, and update live issue #21 before ending the cycle.

## Maintainer action
Physical Wi-Fi bind test after a qualified APK is available; no other technical input or PR merge approval needed now. A fresh chat message is needed to resume execution if the conversation turn ends. No background execution promised.
