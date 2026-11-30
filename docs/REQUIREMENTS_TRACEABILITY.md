# TangKey 0.9 requirements-to-evidence matrix

Baseline: eighth full PR #33 run [46375514801](https://github.com/majhaw/TangKey/actions/runs/46375514801), job 141701989859, head a50b41a08d27db50b749153148038dcdbbe5206e, exact tree 29bd608fc824d8c376a0e30ca9b9126954c9dfb7. All required steps passed, 146 instrumented methods executed on API29 x86_64. The following references identify reviewed source/test classes at that baseline, with the latest develop-only additions marked pending. See SRS.md for normative text; no requirement is removed or downgraded here.

**A** = automated evidence meets the stated component-level behavior; repeat on the final candidate tree. **P** = partial evidence, physical, integration or security disposition still open. **N** = not run for this candidate. These are evidence statuses, not production acceptance. Physical case numbers refer to PHYSICAL_09_CAMPAIGN.md. Host Clevis/LUKS2 on a disposable regular file is not physical Pi boot. Source and fixture results never substitute for a missing device observation.

## Functional requirements (20)

| ID | Status | Implementation and eighth-run evidence | Remaining acceptance |
|---|---|---|---|
| FR-101 | A | TangProtocol; TangProtocolTest advertisementRoutes/successfulRecovery/strictPathsAndMethods; both host Clevis HTTP engines passed. | Repeat real Android endpoint cases 08, 17, 18. |
| FR-102 | A | Es512, PublicJwk, IdentityKeyring; CoreTest canonicalThumbprintMatchesJose/advertisementVerifiesWithReferenceJose; retained-generation tests and host reference. | Compare actual pinned advertisement and all generations on device, 02, 04, 08. |
| FR-103 | P | OpenSslEcmrCandidate/ecmr_jni.c; CoreTest ecmrMatchesReferenceJoseForGeneratedKeys, NativeCryptoTest exactScalarOrderBoundary, host Clevis roundtrip. | Patched provider, actual ARM and Pi recovery/boot, 08, 17, 18. |
| FR-104 | P | RecoveryServicePanel displays pinned encrypt command; new PinnedClevisCommands binding template and four JVM methods on develop only, 22 local standalone assertions. | Exact-tree UI/build test, actual pinned command copy, verified disposable target and client, 08, 17. |
| FR-201 | P | IdentityMaterial, AndroidIdentityStore; distinctStableIdentity, explicitProvisioningAndReopen, signingAndRecoveryUsePersistedIdentity. | Actual process death/reboot and package migration, 01, 02, 14, 18. |
| FR-202 | P | AndroidIdentityStore; encryptedRecordAndNonExportableWrappingKey, authenticatedCiphertextRejectsTamper. | Real Android Keystore/provider, not hardware isolation of Tang scalar, 02, 18. |
| FR-203 | A | AndroidIdentityStore; missingRecordDoesNotRegenerate, missingKeystoreKeyDoesNotRegenerate, interruptedProvisioningFailsClosed, tamperedV2RecordUnavailableAndNeverFallsBack. | Physical preservation, refusal and migration, 01, 06, 18. |
| FR-204 | P | IdentityPanel, IdentityKeyring, RotationActions, RetirementActions; retention, exact retirement, authenticated backup and stale snapshot tests; host old/new and retired recovery. | Real UI fresh credential, independent restore and fallback, 04, 05. |
| FR-205 | P | IdentityBackup, BackupWorkflow, SecureBackupActivity/SecureRestoreActivity; wrongCredentialAndTamperReject, restoresSamePublicIdentityAndRecoveryUnderNewWrappingKey, previewAuthenticatesWithoutMutatingAndConfirmationConsumesInput, credentialFilePresentationIsConsumedAndMustBeSelectedAgain. | Independent durable archive and restore, actual picker cancellation, package migration, 02, 03, 18. |
| FR-301 | P | ServerDefaults, ServerSettings, SettingsPanel; bounds, invalidPortsNeverWrite, ListenerLifecycleTest bindFailureIsTerminal, host rebind 2/2; save confirmation warns about URL changes. | Real same-port restart/collision, changed port and pinned URL, 07, 09. |
| FR-302 | P | AndroidNetworkMonitor, WifiObservationGate, BoundWifiListener, BoundTangDispatcher, native ingress; endpoint/peer/epoch and revocation tests, exact release JNI. | Actual permitted/alternate ingress, link transitions and closure, 08–10, 13, 18. |
| FR-303 | P | SettingsPanel, ServerSettings, RecoveryAuthorization; exact profiles, null/empty client policy, untrusted/invalid address and draft tests. | Actual client filter and AP identity, 07, 10. |
| FR-304 | N | NetworkDiscovery; optional disabled-by-default control reviewed; no real DNS-SD/withdrawal or Clevis resolution proof from CI. | Actual API33+ scoped discovery, case 15; unavailable topology remains NOT RUN. |
| FR-401 | P | RecoveryAuthorization defaultDisabledAndRestart/trustedAutomaticAndBindAddress; ListenerLifecycleTest closes before rebind; TangRecoveryService real invalid-duration refusal. | Physical automatic stability, disable/stop, reconnection, 08–10, 13. |
| FR-402 | P | RecoveryAuthorization, TemporaryStartHandoff; original epoch, monotonic deadline, expiry and no resurrection tests, ticket tests; advisory countdown. | 1/30/900-second real behavior and transition during review, 11. |
| FR-403 | P | BiometricGrant, TemporaryStartHandoff; consumesOneCurrentForegroundSuccess/pauseAndNewRequestRejectOldSuccess; same original-epoch handoff. | Real strong biometric success/refusal/lock and Wi-Fi change, 12. |
| FR-501 | P | TangRecoveryService, RecoveryServicePanel, dashboard and notification controls; invalidDurationCanBeRejectedRepeatedlyWithoutForegroundTimeout, service interlock tests. | Actual foreground/background, notification stop and no stale socket, 06, 13. |
| FR-502 | N | RecoveryBootReceiver, boot preference and explicit restart reminder; platform restrictions reviewed, no current candidate physical lock/boot result. | 13–14, distinguish Android denial from automatic success; actual Pi boot 17. |
| FR-503 | P | RecoveryAuthorization, ListenerLifecycle, BoundTangDispatcher and Android service; permissionLossAndProbeFailureFailClosed, hardNativeFailureAfterNetworkLossRemainsTerminal, closeFailurePreventsRebindAndAllowsCleanupRetry, revocation tests. | Actual permission/identity/network loss, closure and reasons, 06, 10–13. |
| FR-601 | P | Dashboard, panels, secure activities, LocalActivityJournal; DashboardNavigationTest both methods passed; bounded journal, probe report, request counters. | Real narrow/light/dark/accessibility, picker UX, sanitized diagnostics and counters, 01–03, 16, 18. |

## Security requirements (13)

| ID | Status | Implementation and eighth-run evidence | Remaining acceptance |
|---|---|---|---|
| SR-101 | P | OpenSSL 4.1.0 signed/pinned native source, JCA signing, BC public validation; NativeCryptoTest and host JOSE/interop. See CRYPTO_PROVIDER.md for exact multiplication preconditions and memory cleanup review. | Patched 4.1.1 official release/digest/signature, actual ARM/provider review and timing investigation. No whole-path constant-time or secure-heap guarantee. |
| SR-102 | A | PublicJwk, P521; CoreTest rejectPrivateAndUnknownFields/rejectDuplicatesAndTrailingInput/rejectWrongCurveAlgorithmAndPermissions/rejectOutOfRangeAndOffCurve/rejectMalformedUtf8AndOversize; protocol rejection tests. | Repeat final patched binary/host/physical reference. |
| SR-103 | P | TangProtocol sanitized failures/public responses; encrypted key repository and archive; LocalActivityJournal and explicit sanitized diagnostic report. | Actual log/clipboard/UI review, case 16; JVM/native copies and OS privileges remain residual. |
| SR-201 | P | AndroidIdentityStore/IdentityBackup; versioned encrypted atomic records, wrapping key non-exportability, tamper/missing-key/rotation tests. | Real Keystore provider/backing and interruption/reboot behavior; 02, 14, 18. |
| SR-202 | A | Actual release manifest allowBackup=false and legacy/cloud/device-transfer XML checks for all nine domains; release package audit. | Platform behavior on physical device, migration and actual final APK. |
| SR-203 | P | AndroidIdentityStore fails closed on loss/corruption; identity and keyring tamper tests; provider scalar cleanup review. | Whole-path lifetime/JVM limitations, physical preservation and no silent repair. |
| SR-301 | P | HttpRequestAssembler/NativeHttpCodec, TangProtocol, BoundWifiListener; framing/limits, globalBudgetAndRefill, host loopback pressure/deadline and child revocation tests. | Physical native-socket pressure and timeout, repeat endpoint closure 08–10; host loopback is not native Android pressure proof. |
| SR-302 | A | TangProtocol strictPathsAndMethods/enforceBodyAndMediaType/rejectMalformedAndPrivateMaterial; NativeHttpCodec strictFramingRejectsAmbiguityAndOversize; host interoperability. | Repeat final patched tree and physical client. |
| SR-401 | P | Actual release manifest allowlist, only launcher exported, no debug receiver/diagnostic classes; no app-side advisory traffic. | Physical permission and privacy review; runtime unsolicited traffic not established by manifest alone. |
| SR-402 | P | RecoveryAuthorization, RecoveryBinding, WifiObservationGate, BoundTangDispatcher; unknown/stale/changed policy and in-flight final guard tests; 146 API29 smoke results. | Real network/permission revocation, alternate ingress and callback ordering, 07–13, 18. |
| SR-601 | P | Pinned Gradle/actions/OpenSSL source, full audit: 75 official binary matches, 112 OSV nodes, 37 graph-only nodes, CycloneDX, actual APK digest and native/notice inventory. | AAR-to-APK comparison, native patch, manual build/runtime dependency/security/license dispositions. Post-build comparison is not pre-execution plugin/metadata verification or full reproducibility. |
| SR-602 | N | Unsigned release artifact and explicitly debug-labelled build qualified automatically; existing isolated test signer prepared for release variant. | No 0.9 signed test artifact yet; verify exact source digest/certificate and production fail-closed procedure; production signing unauthorized. |
| SR-603 | P | Reviewed isolated sign-test workflow, exact-tree proof policy and 25 CI policy tests; no new secret scope or production credentials. | Actual 0.9 nonproduction signing path, final reviewed workflow and credential boundaries; no assertion of secret scanning completeness. |

## Decision and remaining gates

- Do not merge/distribute the eighth snapshot as an accepted RC. It is an automated baseline with OpenSSL 4.1.0, not the future patched tree.
- Preserve all physical campaign prerequisites and the signed debug upgrade certificate. Record actual result per applicable case; no physical PASS inherited from API29 or the 0.8 partial campaign.
- Native provider, runtime/metadata/build integrity and release signing reviews must explicitly record residual risks. No zero-advisory or fixture-only clearance. Review current patched provider and exact source/binary evidence.
- The latest develop changes (AAR provenance, binding template) require a new coherent full CI once the patched OpenSSL archive is official. Record exact new head/base/tree and repeat the matrix evidence references. Production 1.0 remains unauthorized.
