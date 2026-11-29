# Development state

## Snapshot
2026-11-29. Permanent develop branch adopted at maintainer request. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21). Active source and docs on develop; main contains qualified milestones.

## Verified baseline
main 361c2bf12bf91c47edceacf3fbd51c697ea88708, tree 2af27cafc129ac80c85565358fdcb2e77be50fc4. PR #20 full run 46260832106 passed 125 application + 8 CI policy tests; post-merge run 46261574268 confirmed exact full-tree reuse in 15s. Physical Wi-Fi bind-only positive; no recovery.

## Open work
Develop created from PR #25 head ee0c096b493829d7c495900903ddfe0706f2f161, preserving its full implementation and history. Run 46261917381 built successfully but 35 instrumentation tests included one failed assertion in cancellationAndTimeout: compared enum to Result rather than result.status. Corrected assertion in this development commit; no test removed or bypassed. Existing PR #25 will serve as first frozen milestone for qualified physical-test APK. Fresh full CI pending; expected 131 application + 8 CI policy tests.

## Decisions and risks
Direct commits on develop do not trigger routine builds; only milestone snapshot PRs to main, manual/weekly checks and existing main policy. No open PR directly from develop. Maintain full security qualification, main protection, documentation and issue #21. Listener has observed cancellation, not atomic network revocation; physical ingress/closure unqualified; no real keys or recovery.

## Next actions
1. Verify PR #25 exact corrected snapshot CI; merge if fully qualified/current base. Check post-merge reuse and reconcile develop with main without force, preserving newer commits.
2. Provide qualified debug APK for physical Wi-Fi handshake, idle timeout, Stop/background/network-change closure and controlled negative ingress tests. Do not infer isolation from bind-only.
3. Continue direct commits on develop; batch coherent milestones and document changes each cycle. Maintain issue #21 with both branch SHAs.

## Maintainer action
No routine merge approval needed. Physical test when qualified APK is available.
