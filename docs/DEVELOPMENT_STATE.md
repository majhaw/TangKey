# Development state

## Snapshot
2026-11-29. Grouped physical campaigns. #28 merged and corrected qualified APK available. Read [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21).

## Verified baseline
main 2394ff0ca0c9b13279be4241cebb48f1626c525a, exact qualified tree 57bd5514fb0a0aa93f2859812dea1f270c49ef66. #28 full run 46276694745 success, 200 application (23 core, 96 instrumented) + 8 CI tests, 8m23s. Both JDK and Netty disposable Clevis/LUKS2 rotation old/new/fallback and offline scenarios passed. Artifact 15317165218 expires 2026-12-02T15:16:39Z. #28 includes archive IO, callback-assisted TCP cancellation, detailed native operation stages, foreground prerequisite refresh, Android API, verified AP detection and explicit draft addition/save, clearer Keystore wrapping status. Physical correction of EINVAL is not established. #26 owner report: tests 1/3 FAILED stage7 errno22 NATIVE revocationObserved=false; 4 not performed; 6 identity creation OK hardware indication not seen; 11 functional denial OK but stale location UI; 12 untrusted Wi-Fi OK; 13/14 not tested; 2/5/7/8/9/10 unreported.

## Open work
Independent develop backup workflow (eleven new instrumentation tests) requires exact confirmed full public snapshot for export under repository lock, single-use in-memory session, verified ciphertext write before one-time credential display, strict lowercase hex reentry, completion or abort clears owned credential, observed monotonic five-minute expiry. Provider IO outside credential lock: close clears owned credential even during blocked write; late success denied, orphan ciphertext possible. Restore authenticates complete archive, returns public generation preview and archive digest only; fresh credential/confirmation, exact archive check and pristine repository recheck. Actual V2 repository stale export and full-ring preview/restore test, concurrent blocked writer and expiry tests. Expected later 211 application (107 instrumented) + 8 CI tests, not yet compiled/qualified. Secure export UI/picker implemented in this increment; restore UI, rotation confirmation and physical lifecycle qualification pending. Reconcile current main as additional parent while preserving workflow and detailed physical protocol.

## Decisions and risks
No real recovery, disk binding, retirement or production release. Physical callback/teardown/closure and controlled alternate ingress remain unqualified. AP labels not authentication; explicit trust selection. Backup confirmation/readback is not independent recovery proof or provider durability; no guaranteed zeroization, async expiry, power-loss or rollback protection. No credentials in logs or saved state; actual UI must enforce foreground lifecycle and secure window. No destructive reset. Group campaigns.

## Next actions
1. Owner may install qualified #28 APK (artifact above) and execute grouped N1/N2/N3/U1/U2/U3/U4 protocol in PHYSICAL_QUALIFICATION_28.md. Exact buttons, expected statuses, old port closure; no external AP app or alternate topology needed. Keep private identifiers local; unreported #26 outcomes optional. No repeated identity initialization.
2. Continue independently on develop: review secure export UI, implement secure restore document selection, authenticated public preview, fresh credential reentry and explicit pristine-target confirmation. Review before enabling rotation, maintain fallback and retained generations. Qualify coherent next milestone.
3. Real service/descriptor ownership and activation gated by physical ingress and lifecycle evidence. Keep issue #21 current.

## Maintainer action
Qualified artifact https://github.com/majhaw/TangKey/actions/runs/46276694745/artifacts/15317165218 available. Grouped physical campaign; independent development can continue now. No routine merge approval needed.


## Secure export screen increment (unqualified)
Debug-only nonexported secure Activity, launched from Compose diagnostics. Explicit full public snapshot confirmation, ACTION_CREATE_DOCUMENT before generation, transient content URI only, background verified ciphertext write, one-time custom Canvas credential rendering, in-app masked hexadecimal keypad with no IME, clipboard, autofill or saved secret state. FLAG_SECURE, obscured touch rejection, foreground epoch gate, pause/destruction cleanup, observed 500 ms expiry checks while active. Late worker registration is rejected and wiped; blocked provider may leave ciphertext and block that Activity's single worker. Android UI/rendering and accessibility copies cannot be guaranteed cleared; no independent recovery proof. Four additional instrumentation tests for epoch and keypad (111 instrumented expected; 215 application + 8 CI), not compiled or executed. Restore UI, real picker/device lifecycle tests and rotation remain pending. No actual recovery or retirement.
