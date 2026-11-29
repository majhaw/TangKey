# Development state

## Snapshot
2026-11-29. Qualification evidence after merging CI optimization #23. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21) and reconcile actual refs, checks and logs before acting.

## Verified baseline
main 2220d239cfe221c63bd0f14ec583ab7be8e65301, tree ab1106f98368ed457e6b21239554a48f209c6eb8. PR #23 merged after exact-head run 46259697976, mode full, 120 application tests and 8 CI policy tests passed, all interoperability/build/packaging checks passed, exact tree marker successful. Run wall interval 8m54s; Gradle cache saved, reuse not yet measured. Previous #19 post-merge run 46259295769 passed. See CI_OPTIMIZATION.md.

## Open work
- This documentation-only PR records actual evidence for #23 and qualifies the docs path. Do not claim the docs path or reuse works until their actual successful run logs are checked.
- PR #20 Wi-Fi bind-only diagnostic: prior run 46256570497 passed 125 tests on head 45a5e4289fd2b033a4a74d4d8f5f32f9fda4b418. Owner physical test positive. Synchronize after this docs PR; retain CI policy and continuity files. Full qualification required.

## Decisions and risks
Full suite remains mandatory for all code/unknown changes; exact-tree reuse is conditional on API evidence. No native/test-output cache. No LAN recovery or production release. API 36 arm64 owner loopback and bind-only positive; actual negative ingress, descriptor ownership, network revocation and closure still unqualified.

## Next actions
1. Verify documentation-only PR success and actual mode/steps/timing. Merge exact qualified head on current base; inspect post-merge reuse and timing or full fallback.
2. Reconcile #20 with current main, include observed CI measurements and qualification evidence in its snapshot. Run full suite, verify exact tree and merge.
3. Develop a bounded dummy Wi-Fi listener with no Tang protocol or real key material, then qualify positive/negative ingress and revocation on physical hardware.
4. Update this snapshot per PR and live issue #21 every cycle.

## Maintainer action
None now. Physical bind-only completed; next physical test only with qualified dummy listener APK.
