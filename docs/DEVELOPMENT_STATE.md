# Development state

## Snapshot
2026-11-29. PR #20 reconciled with current main after CI optimization. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main a1f1f40e4fccfb11b22b5eba8338871df19a647a. PR #23 full qualification: 128 tests in 8m54s. PR #24 docs-only qualification run 46260611231 succeeded in 8s; main reuse run 46260650236 succeeded in 34s, exact tree 6b071697321b8aa54b1ae580fa3d8b03f8f931be. No Android build in either lightweight run. Earlier #23 post-merge full run 46260521592 cancelled by newer main push; exact #23 PR full qualification remains valid. Full functional PR reuse still to be observed.

## Open work
PR #20 bind-only Wi-Fi diagnostic: 125 application tests previously passed; physical owner result BOUND_NOT_LISTENING stage 0 errno 0. This synchronized head adds CI evidence and throughput policy; full CI pending. No real LAN listener or keys.

## Decisions and risks
Prioritize functional progress, batch related changes and documentation, avoid administrative PRs and redundant polling. Preserve mandatory build-debug, strict main protection, full code/security qualification and fail-closed reuse. Actual ingress isolation, revocation and physical listener still unqualified. No production release.

## Next actions
1. Verify #20 full CI and merge qualified head; inspect post-merge reuse only once.
2. Implement bounded dummy Wi-Fi listener and physical positive/negative ingress tests, without keys or Tang endpoints.
3. Update live issue #21 once per cycle; batch versioned documentation into functional PRs.

## Maintainer action
None until a qualified dummy-listener APK is available.
