# Development state

## Snapshot
2026-11-29. Direct development on develop; Wi-Fi milestone #25 merged. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 3152820cc60ae26c1f29f71b99090a6669e83f53, exact qualified tree 75c9bcb0d03fa477140fc86b5513311e236411ea. #25 run 46262979902 passed 131 application + 8 CI policy tests (35 instrumented), 9m09s, full Clevis/LUKS2 checks. Debug artifact 15310903985 expires 2026-12-02T12:43:23Z. Physical loopback, bind-only and positive TCP handshake owner-reported successful; idle TIMEOUT stage 0 errno 0 also owner-reported successful; manual Stop CANCELLED_OR_CHANGED stage 0 errno 0 also owner-reported successful; independent closure, background/network-change cancellation and alternate-interface rejection pending. This develop commit reconciles main while preserving the identity panel.

## Open work
Develop includes experimental identity panel and local settings editor (port, exact trusted profiles, optional private IPv4 client allowlist). Explicit save confirmation; compare persisted canonical snapshot under store lock, reject stale/unavailable record. No DNS, no automatic reset or network activation. Six identity and eight settings action tests added since #25, next milestone expects 145 app tests (49 instrumentation) + 8 CI policy tests. No build yet for these increments.

## Decisions and risks
Debug-only preferences and identity; no real disk binding/recovery. Settings snapshot CAS is process-local, not rollback protection; save confirmation warns about Clevis URL changes, network labels are not authentication. No permissions UI yet; foreground/network revocation remains unqualified. Do not disclose personal network identifiers in public issue. No per-commit CI on develop.

## Next actions
1. Positive physical #25 handshake reported ACCEPTED_BOUND, stage 0, errno 0. Idle timeout reported TIMEOUT, stage 0, errno 0. Explicit Stop reported CANCELLED_OR_CHANGED, stage 0, errno 0. Remaining background/network change, external closure and negative ingress tests (docs/WIFI_LISTENER_DIAGNOSTIC.md); record sanitized results.
2. Implement explicit network permission/readiness UI and integrate local configuration only in disabled mode; qualify coherent identity/settings/readiness milestone.
3. Continue production descriptor ownership/revocation only with appropriate ingress evidence. Update issue #21 every cycle.

## Maintainer action
Qualified #25 APK available: https://github.com/majhaw/TangKey/actions/runs/46262979902/artifacts/15310903985 . Positive handshake, idle timeout and explicit Stop complete. Verify old port refuses connections after Stop, then test background/network change; controlled alternate-interface rejection only with route evidence. Report status/stage/errno only. No routine merge approval needed.
