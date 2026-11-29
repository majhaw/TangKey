# Development state

## Snapshot
2026-11-29. Direct develop work, grouped physical campaigns. Milestone #26 merged, next physical APK available. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 01f55c21e685e543a0e17a28e09eafdd72f9568a, exact qualified tree 49ac15c736e11e1cd3a9cb9ec98c01852ff4baec. #26 full run 46266385848 passed 158 application tests (62 instrumented) + 8 CI policy tests; debug APK artifact 15312164493 expires 2026-12-02T13:23:30Z. Includes identity/settings UI, explicit runtime permissions and disabled readiness preflight, transition diagnostic failure origin and native close-error reporting. No physical qualification of these additions yet. #25 owner reports positive loopback, bind, handshake, timeout, Stop; grouped campaign 7/9 conforming, active Wi-Fi-to-5G FAILED (stage/errno unknown), 5G-only NO_ELIGIBLE_WIFI correct refusal but alternate-interface isolation inconclusive.

## Open work
Independent develop work preserves volatile local activity history (six instrumented tests), adds encrypted single-identity backup and pristine-only restore (seven instrumented tests). AES-256-GCM, fresh independent random 32-byte credential per export, fixed authenticated envelope, validates both key pairs before mutation, new Keystore wrapper, refuses existing/unavailable target. No file/UI export or real disk use. KEY_LIFECYCLE.md defines lossless authenticated keyring migration and old recovery retention. Develop now adds bounded four-generation plaintext keyring codec/operations (eight JVM tests): lossless v1 conversion, rotate without deletion, retained exact exchange recovery, active-only advertisement and dual signature for explicitly requested retained signer. Repository now supports explicit confirmed snapshot-checked V1-to-V2 rotation, single authenticated AtomicFile holding all generations, legacy read and export, V2 all-generation backup/restore with six new instrumentation tests. No automatic migration, retirement or rotation/export UI; no active service. Expected 185 app (23 core, 81 instrumented) + 8 CI tests. Not compiled or tested.

## Decisions and risks
No real recovery, disk binding, production signing or release. Physical transition failure root cause unknown; improved diagnostic is investigative, not a proven fix. Total connectivity loss and controlled alternate ingress remain unverified. Backup clones identity; separate credential/archive, no reliable JVM/provider zeroization, no rollback or interrupted restore repair guarantee. V2 backup includes all generations; physical interruption, rollback and reference Clevis rotation remain unqualified. Retirement is not implemented. Group physical campaigns; no per-commit CI.

## Next actions
1. Owner uses qualified #26 APK for grouped physical campaign: Wi-Fi-to-5G active listener (all diagnostic fields), old-port closure after restoring Wi-Fi; total connectivity loss and controlled alternate ingress if feasible; identity confirmation/persistence/reboot, settings validation/persistence, permission denial/grant/location toggle and trusted/untrusted readiness. No real disk binding or destructive reset; no personal network identifiers.
2. Continue independently on develop: backup UI and safe encrypted file/credential handling design, reference Clevis rotation qualification and safe backup/rotation UI design, local dashboard. Repository migration and all-generation backup implemented; review and qualify next milestone. Qualify only coherent milestone; preserve #26 evidence.
3. Production ingress ownership/revocation and real protocol activation gated by physical evidence. Keep issue #21 current each cycle.

## Maintainer action
Qualified APK https://github.com/majhaw/TangKey/actions/runs/46266385848/artifacts/15312164493 available. Report next grouped physical campaign; mark unavailable controlled route inconclusive. Independent development can continue before results. No routine merge approval needed.
