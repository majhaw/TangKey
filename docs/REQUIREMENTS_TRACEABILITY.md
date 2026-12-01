# TangKey requirements-to-evidence matrix — current pre-1.0 review

## Current requirements-to-evidence matrix

Normative source: SRS.md, **35** requirements (21 FR, 14 SR), including FR-305 and SR-403 (external VPN requirements added after the historical 33-row table). All IDs appear exactly once in this current matrix; historical material is retained below. This is a review of available evidence, not a declaration of final acceptance. A = automated component evidence, P = partial with remaining physical/security/integration gate, N = no qualifying evidence for indicated requirement. Historical physical reports remain attributed to their original candidate; nothing in this table marks the new develop tree qualified.

Automated baseline B42: main f45d2db6989403cdd4f5baaaf9ccff163abf34d0, tree 1073cebe61d377ad1ca72ced786607fd4f95e52a, full run 46590484683, 168 API29 + 101 API36 + separate VPN fixture, host Clevis/Debian13, packaging and audits PASS; main reuse 46598653469, signer 46598733822 SUCCESS. Physical P38: nine valid reported network subcases, exact #38 candidate. P39: 11/11 owner-reported physical checks on #39, issue #21 comment 7296283195; ARM aarch64 API36 AndroidOpenSSL functional report, VPN and disposable LUKS2 image, separate release-test restore and declared recovery, notification/temporary/journal/discovery/reboot reminder. P42: C08, C06-A/B, C07-A/B owner-reported PASS on exact #42 Debug build github:46590484683:1, notification button usability reservation. No inferred device result for changed binaries, unreported subcases or Release-test #42.

| ID | Status | Current evidence and implementation | Remaining acceptance |
|---|---|---|---|
| FR-101 | P | TangProtocol + host reference B42; P38/P39 endpoint recovery. | Actual disposable Pi boot and final endpoint delta. |
| FR-102 | P | Es512/PublicJwk/IdentityKeyring, host JOSE/B42, P39 pinned Clevis and identity compare. | Physical retained-generation advertisement/rotation when safe. |
| FR-103 | P | OpenSslEcmrCandidate, scalar boundary/core tests B42; P39 ARM functional and Pi regular-file recovery. | Provider timing disposition and actual Pi boot. |
| FR-104 | P | PinnedClevisCommands, actual installed UI P39, host pinned binding B42. | Real boot only on approved disposable storage. |
| FR-201 | P | AndroidIdentityStore encrypted persistence tests B42; P39 in-place preservation. | Physical process death/reboot and full multi-generation migration where applicable. |
| FR-202 | P | AEAD/Keystore/tamper tests B42, P39 identity and restore. | Hardware wrapping interpretation and physical lifecycle, not EC hardware isolation. |
| FR-203 | P | Missing/corrupt record fail-closed B42; P39 update preservation. | No silent replacement on residual hardware failure scenarios. |
| FR-204 | P | IdentityKeyring/RotationActions/RetirementActions, retention and old/new/retired host B42. | Disposable multi-generation physical rotation/retirement with independently verified fallback; never mutate needed identity. |
| FR-205 | P | BackupWorkflow/secure activities, B42 negative tests; P39 independent release-test restore and verify. | Applicable multi-generation/SAF cancellation and changed C05 route, no repeat destructive migration. |
| FR-301 | P | Settings validation and native rebind B42; P38/P39 operation. | Unreported collision/changed-port device case if necessary. |
| FR-302 | P | BoundWifiListener/BoundTangDispatcher/native ingress, B42; P38 real scoped tests. | Residual Wi-Fi-specific alternate ingress/permission closure evidence where missing. |
| FR-303 | P | ServerSettings exact allowlists/AP profile B42; P38 physical network campaign. | Unreported specific AP/client deny cases. |
| FR-304 | P | NetworkDiscovery B42; P39 DNS-SD present then withdrawn, unrelated service remained. | Final applicable changed-path regression only; do not extend to VPN. |
| FR-305 | P | AndroidVpnMonitor/VpnSessionGate/BoundWifiNative explicit session and allowlist, B42 same-handle underlay denial + old grant denied; P38/P39 physical VPN. | Residual A+ witness limitation retained; revalidate only changed runtime/affected hardware cases. |
| FR-401 | P | RecoveryAuthorization, lifecycle B42; P38/P39 automatic and Stop. | Any residual Wi-Fi mode/disabled behavior not established on final candidate. |
| FR-402 | P | Monotonic deadline and epoch/ticket tests B42; P38/P39 expiry. | Missing duration extremes/pending-review transition as applicable. |
| FR-403 | P | BiometricGrant/TemporaryStartHandoff B42; P38 biometric. | Unreported strong-biometric refusal/lock/Wi-Fi subcases where applicable. |
| FR-501 | P | TangRecoveryService/notification policy B42; P39 notification Stop and P42 permission state/denial. | New unique button, permanent-denial route and relevant actual revocation/closure. |
| FR-502 | P | RecoveryBootReceiver conditional policy B42; P39 modern reminder. | API29 physical first-unlock boot and any missing locked-screen behavior; platform restrictions explicit. |
| FR-503 | P | Policy/lifecycle/interlock and actual service refusal B42; P38/P39/P42 network and permission feedback. | Applicable actual permission-loss/identity-unavailable closure and changed notification UX. |
| FR-601 | P | DashboardNavigationTest B42 and P39/P42 navigation/theme/insets/About. | New version identity, public menu and single green button; narrow/accessibility review. |
| SR-101 | P | Reviewed provider primitives, B42 native/core tests, P39 ARM synthetic functional and exploratory timing. | Value-dependent BN import/comparison, JCA lifetime and whole-path disposition; new per-ABI configuration evidence pending. |
| SR-102 | A | PublicJwk/P521 strict parsing and native point validation, B42. | Repeat full qualification on exact final tree. |
| SR-103 | P | Public-only protocol, encrypted storage, sanitized journal/report, secure windows B42; P39 journal. | C05 public-only menu/secure windows and device synthetic capture test; JVM/native lifetime residual. |
| SR-201 | P | AEAD atomic authenticated record, tamper tests B42; P39 in-place/restore. | Residual physical interruption/reboot and actual wrapping behavior. |
| SR-202 | A | Actual release manifest and backup-rule audit B42. | Verify final APK and applicable platform behavior. |
| SR-203 | P | Missing/corrupt identity fail closed B42; source-level memory ownership review. | Whole-path copies/zeroization and residual real device behavior. |
| SR-301 | P | Bounded framing, connection/work/deadline/rate tests and native fixture B42. | Physical native pressure where genuinely missing; advertisement cost not covered by /rec quota. |
| SR-302 | A | TangProtocol and NativeHttpCodec strict methods/paths/framing/schema B42. | Final host/actual client regression. |
| SR-401 | P | Release manifest, permission allowlist and diagnostic exclusion audit B42. | Final privacy/permission review; manifest alone not unsolicited-traffic proof. |
| SR-402 | P | Recovery authorization and final guard/epoch tests B42; P38 network and P42 denial. | Residual actual closure/permission/race evidence; no atomic revocation claim. |
| SR-403 | P | Exact interface, endpoint/peer filters and per-session consent; B42 actual fixture and P38/P39 VPN. | A+ bounded telemetry residual explicitly recorded; no claim of VPN/client cryptographic identity. |
| SR-601 | P | B42 signed/pinned sources, resolved inventory, SBOM, Maven/AAR origins, advisory/notice/ELF audits. | New version and ABI evidence, fresh dependency/advisory dispositions; no zero-advisory clearance or reproducible-build claim. |
| SR-602 | P | B42 isolated nonproduction signed candidates, exact source/signature evidence; new version guard pending. | Production approval, separate certificate, fail-closed production procedure, no in-place test-to-production claim. |
| SR-603 | P | B42 reviewed protected-main exact-tree reuse/signer, read-only qualification token and isolated environment. | Review new signer version checks; final credential boundaries and no production signature. |

## Current release blockers and decision

Actual Pi 5/Trixie LUKS2 boot/fallback (17b) is NOT RUN; P39 image test explicitly actualBootTest=false. Whole-path cryptographic side-channel/provider/security disposition remains open despite functional ARM evidence. No physical PASS is inferred for an unreported subcase or a changed APK. Complete the next full qualification and audit of exact signed APKs before one consolidated physical delta; no production signing/publication without explicit final approval.

## Historical matrix and evidence (superseded for current status)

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


### Maintainer decision — continue 0.9 qualification with OpenSSL 4.1.0 (2026-11-30)

The maintainer explicitly instructs continued development and qualification using the existing official pinned OpenSSL 4.1.0, followed by migration to 4.1.1 when officially available. This supersedes the previous scheduling decision to hold the next automated qualification until the upstream patch. Preserve current archive verification, build pins, security tests, reviewed scope, fail-closed controls and all residual-risk findings. No assertion that 4.1.0 is vulnerability-free or that preliminary interface review is a complete reachability proof. This decision authorizes continued testing, not production signing/publication or a blanket waiver of security acceptance criteria. Requalify the current develop tree with the pending graphics AAR attribution and FR-104 command-template regressions using the existing milestone PR #33; record exact head/base/tree and actual results. Evaluate any controlled physical candidate and remaining security gates against the actual qualified evidence before distribution. Migrate to the official 4.1.1 archive after publication and verification of its integrity and compatibility, and repeat applicable full qualification; do not inherit the 4.1.0 evidence as proof of patched binaries. No version or runtime change in this documentation increment.


## Verified 0.9 nonproduction candidate — 2026-11-30

Main 6dfd4d861db86bad0a15be6fb6610684f2a75eb6 / exact tree 26f0dc017b717b5e99f945bca2a9fc1770cac631. Post-merge full run 46385701238 job 141735361794 succeeded, including exact-tree marker, 73 policy JVM tests, all 146 API29 instrumentation tests, host Clevis, both build/lint and all audits; not a reused proof. Automatic signing run 46387482379 jobs 141741357481 and 141741463508 succeeded on the same main/tree, using full main source run 46385701238. No manual dispatch or production credentials.

| Variant | Signed artifact ID | APK SHA-256 | GitHub expiry UTC |
|---|---|---|---|
| 0.9.0-dev-debug, code 900 | 15360604791 | d4f37dcd1287b4054845cf032233c30cd2485e143b864184c9b66e5241c0158b | 2026-12-03 09:07:25 |
| 0.9.0-dev, code 900, release test only | 15360958378 | c6d2dff7201e0de73d502e8879fb577275ececf93a195a1e7c1a2c033edce37b | 2026-12-03 09:07:28 |

Download links: https://github.com/majhaw/TangKey/actions/runs/46387482379/artifacts/15360604791 and https://github.com/majhaw/TangKey/actions/runs/46387482379/artifacts/15360958378 . Both use the stable nonproduction signer certificate SHA-256 5c7ea0227c3d2851dfb3d65a31ae67a76e28c4e28e1b084d4d9a877e9f2fd56f, same as 0.8, CI apksigner v3 verification succeeded. Independently downloaded five ZIP artifacts and verified their GitHub SHA-256, ZIP CRCs and embedded APK checksums: signed debug 15360604791 (4ecc2527995e3c23783c26454a11ff9b32d5ee959997eb0ee73ed08c125aa07c), signed release 15360958378 (110c22121a00a4c8654da33d4e351f787d6796eaaafd625121c65234cd868da1), source debug 15361231557 (8892eb016f88a6774882db131b15d0e62543600cf5de2f2047b8fb07388adcfe), source unsigned release 15361521103 (43a553fa272dd6709f7f63bbceb6f47e3c3be158d7e325b92a9787b84b256030), audit 15361062273 (fb8f2739bd907bdd527e7577f5637ee001a314ed1e08ba7c1925c709bd5e0fe3). QUALIFICATION.txt source/tree match exact successful main run. Local independent limited APK v3 check: single RSA3072 signer, pinned DER certificate SHA-256, signer public key equality, RSA PKCS#1 SHA-256 signature over signed data and recomputed chunked APK content digest, both pass; not a second official apksigner execution. Debug source has 206 ZIP members, all content hashes unchanged; signed APK has three additional META-INF signature-related files. Release all 201 ZIP members identical by content hash. Unsigned release APK SHA-256 9bc15e0a6fa31c7e7de9873992f4a0a1d66217790f320f269e7253b88c9df6fc matches native/license/graphics/SBOM root evidence and source digest in signed artifact; actual 12 ELF and 54 notice hashes verified, four graphics-path source ELFs byte-identical to APK. OpenSSL 4.1.0 retained per maintainer instruction. No security clearance from zero OSV matches or test results.

Handover authorized for controlled physical testing only. Use debug as in-place upgrade over stable-signed 0.8, no uninstall or clear data. Release is separate package and test certificate, only pristine backup-based migration; future differently signed production APK cannot upgrade it in place. Preserve independently recoverable backup/fallback, do not select real disks, stop both servers before switching packages. Execute grouped 18-case PHYSICAL_09_CAMPAIGN with unavailable prerequisites marked NOT RUN; do not infer physical pass. Previous draft pending status is superseded by these exact signed artifacts. All physical observations, provider whole-path timing review, eventual official OpenSSL 4.1.1 migration/requalification, production signing and publication remain open. No further CI solely for documentation. Next action: collect consolidated maintainer physical report; batch corrections, then separate patched-provider/full final qualification as applicable.
