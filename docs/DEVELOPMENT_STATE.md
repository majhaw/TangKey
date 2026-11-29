# Development state

## Snapshot
2026-11-29. Direct development on develop. Frozen Wi-Fi milestone #25 remains unchanged while the next identity UI increment is developed. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 361c2bf12bf91c47edceacf3fbd51c697ea88708; #20 125 application + 8 CI tests; positive physical Wi-Fi bind-only. Frozen #25 head 9666d1fd6e6dc3fa9af6e555dc468e0e63683cf0, corrected assertion after initial failed CI; run 46262979902 pending at authoring. No real LAN recovery.

## Open work
Develop adds an experimental identity panel (FR-201/202/203/204/601 subset): read-only status, explicit confirmation and current-state recheck before initialization, public signing/exchange SHA-256 thumbprints, reported hardware backing for AES wrapping only. No automatic provisioning, repair, reset, rotation/export or protocol activation. Six new instrumentation tests for the action boundary; next full develop milestone expects 137 app tests (41 instrumentation) and 8 CI tests. No build triggered on develop.

## Decisions and risks
Identity is debug-only and must not be used for actual disk binding. Store rechecks durable evidence; unavailable identity cannot be overwritten. Status is a last-read local observation, not authorization. UI and physical Keystore, process death/reboot, backup/export/rotation, production ingress and permissions unqualified. Frozen #25 is independent of this work; preserve newer develop commits when merging/reconciling.

## Next actions
1. Verify #25 exact CI, merge if successful; reconcile develop non-destructively with new main preserving identity panel changes. Provide qualified debug APK for physical Wi-Fi handshake/closure/negative ingress.
2. Continue next develop increment (local settings UI / explicit runtime permissions and network readiness), then qualify a coherent milestone; no per-commit build.
3. Keep current docs on develop and live checkpoint issue #21 each cycle; no real recovery or release.

## Maintainer action
Physical test after qualified #25 APK. No routine merge approval needed.
