# RC3 scope — maintainer-directed correction batch

Baseline: signed Release-test RC2 1.0.0-rc.2.1050, main 404a3f5ad56f69fb90e23a05570bc3119edddffc, tree edc1fff4dce7656adbed5732157cc7ec7772d393. See RC2_PHYSICAL_RESULTS.md. Maintainer explicitly authorized complete autonomous RC3 preparation, one grouped qualification/delivery, no intermediate physical test or production release.

| ID | Required behavior |
|---|---|
| C01 | Back or Close from backup child returns to Backup & restore. |
| C02 | Closing backup menu returns to its Settings anchor; identity mutation Close returns to Advanced key management with refreshed identity. |
| C03 | Permanent Backup & restore entry only in Settings; direct first-use import remains available. |
| C04 | Setup guide links scroll to correct Settings section, particularly identity and Android permissions. |
| C05 | All application windows block captures by default. |
| C06 | Settings > Privacy & security > Allow screenshots applies to all app windows, including credential display. |
| C07 | Enable only after successful strong biometric authentication, independently of Recovery; failure/cancellation/unavailability remains blocked. API29 stays blocked because the explicit strong-only platform API starts at API30. |
| C08 | Volatile in-process grant; reset on new application session/process, manual disable immediately; preserve ordinary navigation and configuration recreation. Returning to a still-live background session is not restarting. |
| C09 | Explicit Export to Clipboard, with sensitive clipboard label and credential confirmation. |
| C10 | Export to File: choose separate archive and credential documents before generating secret, verify both readbacks and archive authentication/all generations. |
| C11 | No Clear the clipboard action, instruction or automatic clipboard clearing; recommend independent storage; preserve other secret cleanup. |
| C12 | Show active-inclusive count n/4. |
| C13 | Explicit maximum-capacity explanation; disable rotation at full capacity; re-evaluate after mutation; never delete automatically. |
| C14 | Consistent Active generation and Retained generation 1..3 labels and public fingerprints, including selection and successor. |
| C15 | Successful promotion shows confirmation instead of repeating selection; Close returns to advanced Settings section. |
| C16 | No Refresh identity status control in selection screen; automatic read and exact-snapshot validation. |
| C17 | Explain disabled deletion of active generation when successor is required, provide explicit choice. |
| C18 | Create new identity replaces Continue setup, retaining no-extra-confirmation fresh initialization only. |
| C19 | Successful mutation displays terminal confirmation and Close; preserve backup parent navigation for import. |
| C20 | Explain blocked actions in affected menus and related Recovery/settings controls, without weakening guards. |

No new crypto algorithm, dependency, Android permission, persistent screenshot grant, backup indicator, production key, or network authorization rule. File-provider readback is not proof of durable storage, independent recovery or distinct physical storage. Failed/cancelled writes may leave empty or incomplete documents. Plaintext credential output is explicitly selected; keep it separate. The application cannot guarantee destruction of clipboard/provider copies. Screenshot opt-in also allows screenshots of displayed credentials; do not capture secrets. System/external picker windows are not controlled. Prior C05 public-only menu capture policy and clipboard-clear instruction are superseded.

Regression additions: DashboardNavigationTest (+2), SecureBackupScreenTest (+4), including actual activity navigation/FLAG_SECURE state, simulated grant boundary (not device biometrics), file-write/readback/authentication, capacity, consistent numbering and active deletion reason. Existing applicable tests revised, no intentional reduction in coverage. Expected 179 JVM + 204 API29 + 129 API36 + 1 independent VPN = 513 application checks, plus unchanged script/interop/native/packaging/signing gates. Actual results pending. Version namespace 1.0.0-rc.3, minimum build code strictly greater than 1050; derive number only from authorized run.

Before freeze: complete exact-source pre-compilation review under AGENTS.md; verify scripts, both variants, all required checks, test inventory, signer and previous protected verifier. Open one develop-to-main draft PR only when review complete. No new compile solely for docs. Keep #3 AGP proposal separate pending compatibility review; no production authorization. SR-101/SR-203 remain open for production, physical Pi boot deferred/not run.
