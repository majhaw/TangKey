# Development state

## Snapshot
2026-11-29. CI optimization PR. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21) and verify live refs and CI.

## Verified baseline
main ce87dcf93b90ed189cb834c67f0366b6a4dc40d4, PR #19 merged after successful exact-head run 46258575755, 120 tests including 24 Android instrumentation. PR #22 post-merge run 46258501286 succeeded (7m48s). No real LAN recovery.

## Open work
- CI optimization: documentation-only allowlist, exact-tree post-merge proof reuse, weekly/manual full qualification, scoped Gradle dependency cache; tests and full pipeline pending at authoring. See CI_OPTIMIZATION.md. All code/unknown changes full; no native binary or test-result cache.
- PR #20 previous 125 tests passed, run 46256570497, head 45a5e4289fd2b033a4a74d4d8f5f32f9fda4b418. Owner bind-only physical result positive. Integrate after CI optimization to avoid stacked rebuilds; update docs and rerun on current base.

## Decisions and risks
Preserve required build-debug and strict branch protection, fail closed on missing proof. Only reviewed ordinary Markdown outside build inputs can skip full qualification; never use a reuse result as a new full proof. No production release or LAN activation. API 36 owner loopback and Wi-Fi bind succeeded; actual negative ingress, descriptor ownership and revocation unqualified. See QUALIFICATION.md.

## Next actions
1. Qualify CI optimization including policy tests and full build; merge only on success and current base.
2. Measure actual docs-only PR and exact-tree reuse, record results; inspect fallback if proof unavailable.
3. Reconcile and qualify #20 with latest main; merge. Then implement bounded dummy LAN listener and cross-interface qualification.
4. Update issue #21 every cycle; keep snapshots current.

## Maintainer action
None currently. Physical bind test complete; next diagnostic after qualified dummy listener APK.
