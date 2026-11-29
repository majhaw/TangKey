# CI qualification optimization

## Policy

Retain the existing required build-debug job, strict up-to-date branch protection and complete qualification for every non-documentation or unclassified change. No workflow path filter can strand a required check. Only added/modified ordinary Markdown in the explicit root/docs allowlist is eligible for docs-only qualification; deleted, executable, symlink, unknown, license, build, test, native and CI files force full qualification. Documentation is not a build input in the current Gradle/native configuration; revisit the allowlist before introducing any such dependency. All PRs still run the continuity gate, policy self-tests and validate modified Markdown. No reduced JVM or Android-only security test profile yet: dependency boundaries need independent review first.

For pushes to main, reuse qualification only for a single-parent commit associated with exactly one merged same-repository PR with the matching predecessor and an earlier successful run of this workflow on the exact PR head. Require the exact checked-out Git tree marker and every required successful step (full or docs). Do not reuse proof from forks, qualification trust-boundary changes, a previous reuse run, stale (>7 days) evidence, missing data, or a nonmatching tree. Independently reviewed downstream signing and Dependabot configuration changes alone do not invalidate an exact full PR proof; see the targeted policy below. API or parsing failure falls back to full qualification. No secrets or write privileges; read-only actions and pull request API permissions. The marker comes from the actual synthetic merge checkout. It is emitted only at the end of successful PR qualification. GitHub retains run/job metadata; no separate proof artifact or paid service needed. Review of PR code and CI trust boundary remains mandatory; this is not independent attestation against malicious maintainers or compromised runners.

Weekly Monday 03:17 UTC scheduled and manual runs always qualify fully. Full builds retain all unit tests, interop, instrumentation, native rebuild, signature, attribution and APK checks. Gradle dependency cache uses the existing pinned setup-java action; GitHub isolates PR cache scope. Disable Gradle build-output cache explicitly, so tests execute; do not cache native binaries or test results. Gradle distribution and OpenSSL source verification unchanged. Cache of native outputs, dependency verification metadata and finer JVM/Android profiles are future candidates, not enabled. Use direct commits on develop and one frozen milestone PR at a time; the live issue #21 does not trigger builds.

## Measurements (2026-11-29 baseline)

| Run | Scenario | Observed wall interval (run_started_at to updated_at) |
|---|---|---|
| 46256300178 | #19 full PR | 10m 34s |
| 46256570497 | #20 full PR | 10m 40s |
| 46258575755 | #19 synchronized full PR | 7m 46s |
| 46258501286 | documentation #22 post-merge full | 7m 48s |

These are measured GitHub run timestamps, not billable runner minutes. Optimized measurements pending: require a full workflow qualification, then a documentation-only PR, a matching post-merge reuse and a full functional PR. Record actual mode, duration, run IDs and any fallback; no claim of a speedup until measured.

References: https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows ; https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching ; https://docs.github.com/en/rest/actions/workflow-runs ; https://docs.github.com/en/rest/commits/commits .

## First full qualification after optimization

PR #23 [run 46259697976](https://github.com/majhaw/TangKey/actions/runs/46259697976) succeeded in mode full on tree ab1106f98368ed457e6b21239554a48f209c6eb8. Actual wall interval 8m54s (11:56:30Z to 12:05:24Z); 8 CI policy tests plus 120 application tests executed. GitHub jobs metadata exposes the successful exact-tree marker. Gradle dependency cache saved; warm-cache effect not measured yet. PR #23 merged at 2220d239cfe221c63bd0f14ec583ab7be8e65301. This initial run is not evidence of a full-build speedup. Docs-only and post-merge reuse timings remain to be observed.

## Live selective qualification results

- PR #24 run [46260611231](https://github.com/majhaw/TangKey/actions/runs/46260611231): docs mode, 8 seconds (12:07:20Z–12:07:28Z), continuity and 8 policy tests passed, all costly steps skipped, exact tree 6b071697321b8aa54b1ae580fa3d8b03f8f931be.
- Main run [46260650236](https://github.com/majhaw/TangKey/actions/runs/46260650236): reuse mode, 34 seconds (12:07:47Z–12:08:21Z), same tree; log explicitly cites PR run 46260611231 (docs). No new application tests claimed. Previous docs post-merge baseline 468s; observed reduction 434s (92.7%). The prior #23 post-merge run 46260521592 was cancelled by concurrency on newer main; #23's full PR evidence remains valid.
- Full functional reuse and warm cache timing still pending. No further standalone measurement PRs; record results in the next functional PR and live checkpoint.

Maintainer prioritizes development throughput: batch coherent changes, avoid redundant manual checks and standalone administrative updates; maintain essential CI and security requirements.

Full functional #20 PR run 46260832106 passed in 7m44s; post-merge run 46261574268 completed in 15s (no new build expected; verify reuse log). No further standalone measurement PRs.

## Development throughput policy

Routine direct commits to develop trigger no automatic workflow under the existing push filters (main and ci/android-bootstrap only). No open PR from develop: freeze a separate milestone snapshot branch for qualification when a physical APK or coherent integration is needed. Manual dispatch on develop is available if necessary. Main remains protected; qualified milestones use squash merge and non-destructive develop synchronization. No additional workflow changes needed. Maintain current documentation on develop and issue #21 each cycle. #20 full functional reuse confirmed in 15s (run 46261574268).


## Exact-tree signing reuse optimization (2026-11-29)
Maintainer requested fewer actions and shorter qualification cycles. Verified live #30 source PR run 46291421249 has empty pull_requests, while /commits/0e66254f9e56face998a068e09c7f374d5615391/pulls identifies merged #30 with correct predecessor and head. Share the existing commit-associated PR resolver between post-merge CI reuse and signing. Signing now verifies the original full run against the current protected main tree, pinned workflow ID/path, same repository, positive run/attempt, unique successful build-debug and every required step, exact marker, PR head/predecessor and pre-merge seven-day time bound, or a full run directly on exact main. The signing workflow fetches only the reviewed policy script at the exact main SHA; it does not check out/build a PR or expose signing secrets to verification. Digest, APK, package, certificate and alignment controls unchanged. Six additional regression tests (14 CI policy tests expected) cover missing run association, wrong or ambiguous merge, commit/tree, run/time, skipped/duplicate/reuse/docs and full main. No CI run started: prepare on develop and group into the next coherent milestone. Existing conservative full fallback for .github trust-boundary changes, API uncertainty and scheduled/manual checks remains mandatory; this optimization removes unnecessary full rebuilds for ordinary identical-tree qualified milestones, not the one-time trust-policy qualification. No signing test or new test execution claimed.


## Targeted post-merge qualification reuse (2026-11-29)
Owner explicitly approves narrowing the broad .github fallback after #32 duplicated the full build (main run 46310420264 logged 'CI changed'). On develop, allow ordinary added/modified 100644 entries only for exact .github/workflows/sign-test-apk.yml and .github/dependabot.yml paths, which are not consumed by the Android qualification build. They still require full PR qualification and review; automatic signing independently revalidates the original full proof, source ZIP/APK and certificate. All other .github paths (including qualification planner, self-tests, bootstrap workflow, host tool scripts, new/unknown actions), deletion, mode/type changes retain full fallback. Exact tree, single-parent merge, unique same-repository PR, pinned workflow ID, unique successful build-debug job, required steps and time window retained/strengthened. Main reuse now emits a successful exact-tree reuse marker and automatic signer requires it before looking up the original proof. Manual/scheduled builds always full; no chaining of reuse evidence. Six new policy tests (24 expected in total) cover targeted planning, sensitive/unknown changes, modes/deletion, missing proof, ancestry, event modes and ambiguous jobs; existing automatic test also rejects wrong reuse marker. First adoption itself changes the qualification trust boundary, so may still require one full post-merge verification; later signing-only changes no longer impose recompilation. No extra PR, workflow run, credential change or protection bypass for this optimization. Full PR and integration tests pending next grouped milestone.
