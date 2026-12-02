# RC3 physical campaign — 2026-12-02

Exact installed Release-test: 1.0.0-rc.3.1052, main e80abbf351b1075e409f83618aff3df07c8f9d6e, SHA256 dc2b66a82abaf82ed868c9ce3d871ae0090abeeaa4d6131bb5bc3d5b5fe302e4. Maintainer-reported evidence, not independently observed.

| Case | Reported result | Observations |
|---|---|---|
| RC3-01 | PASS (6/6) | In-place update, identity/settings continuity, no unintended Recovery. |
| RC3-02 | PASS with reservations | Backup menu closes but should restore the exact previous scroll position; fleeting Settings display when opening child; guide destinations not consistently aligned at the top. Configure network wording in conversational test was misleading, not an app defect (F04 rejected). Specific network positioning not independently confirmed. |
| RC3-03 | PASS (8/8) | Recovery can be started with capture authorization enabled; intentionally independent grants. No confirmation of synthetic secret capture/configuration recreation beyond reported checks. |
| RC3-04 | PASS with reservations | Two successive clipboard actions, archive written despite later Cancel, redundant immediate credential reentry; same-destination selection refused but unclear message. Label confusion and requested Export identity wording. Failed-provider-write and independent restore not explicitly reported; do not infer PASS. |
| RC3-05 | PASS (7/7) with reservation | Capacity, labels, successor, interlock reported PASS; after generation/deletion Close goes to Settings instead of advanced parent. Requested parent return for all advanced actions. |
| RC3-06 | PASS (3/3) | No additional observations. |

All six cases declared PASS, three with reservations. No production acceptance or fresh Pi boot evidence.

## Consolidated next correction batch

- F01: preserve exact Settings scroll position when returning from either key menu; handle dynamic layout changes.
- F02: no intervening Settings frame when launching child activity.
- F03: top-align the destination control/section for guide navigation rather than merely making it visible.
- F04: rejected, test wording only.
- F05: single explicit clipboard export action.
- F06: finish preparation/confirmation before asking Android to create or replace output documents; no intermediate Cancel after actual archive write. For two-document export, obtain both final destinations before writing either; Android/provider may create empty placeholders or truncate on selection, cannot promise atomic two-file operation. Explicit incomplete/partial failure; no automatic deletion/overwrite of unrelated documents.
- F07: remove redundant immediate clipboard reentry, retain explicit transfer and verified archive write/authentication, expiry, cancellation and credential cleanup. Independent recovery remains separate, no claim of durable clipboard storage. Review existing confirmation contract and adjust tests, not bypass authentication.
- F08: clear same-destination rejection message.
- F09: Export identity label.
- F10: use the same volatile strong-biometric session authorization for screenshots and UI text selection/copy, label Allow screenshots and text copying, default/new-session/revocation blocked; Recovery independent, explicit credential transfer remains independent. Review editable inputs, native views, Compose text, dialogs, clipboard guards and sensitive display paths. Do not silently relax explicit guarded Clevis command transfer or secret lifecycle; distinguish application selection from system IME/accessibility behavior. No claim OS-wide clipboard protection.
- F11: every advanced child returns to general advanced key menu on Close/Back, refreshed state; only closing parent returns to Settings.

No routine compilation or intermediary APK. Complete all compatible scope, tests, security/release-readiness review and mandatory exact-source preflight before one coherent qualification. Keep installed RC3 as reference. No new physical test requested until candidate ready.


### F06 explicit replacement and interruption refinement — source only
Retain Android ACTION_CREATE_DOCUMENT as default new-file path; add explicit optional existing archive/credential replacement choices before final picker, with prominent previous-content-loss warning. Existing-document replacement uses ACTION_OPEN_DOCUMENT with transient read/write grants; require both actual returned flags before any export data write. Clipboard ignores credential-file replacement option; file method can mix new/existing documents, both final destinations required and distinct before generation/write. No automatic overwrite, URI retention, deletion or provider atomicity guarantee. Preserve exact verified transfer/readback gates. Nonsecret interruption hint survives Activity recreation and reports uncertain/partial output on interrupted dispatched write or picker; no persisted snapshot, URI, credential, or authorization. Existing destination test expanded for intent actions/types/flags and fail-closed read-only grants; no additional methods (519 expected). Actual Android picker/provider support and lifecycle not executed. No new qualification.
