# 0.9 release candidate qualification gate

Prepared during 0.8 full CI; no release variant promotion or signing authorized by this document.

## Scope

1. Reconcile 0.8 physical observations and defects in one coherent correction batch. Real interface isolation, denied recovery, revocation and no silent identity loss are release blockers. No green result from debug callback tests substitutes for device evidence.
2. Audit debug versus release source sets. Move production-capable implementation to shared/production source sets after review; keep diagnostic listener, test-only identity reset, injected namespaces, test grants and test package/certificate isolated. Release must retain stop controls, secure backup, controlled rotation/retirement, platform backup exclusions and no dangerous automatic overwrite. No debug-only native dependency fallback.
3. Use exact reviewed pinned dependencies; generate resolved dependency inventory for release and native components, machine-readable SBOM, check known vulnerabilities and provider constant-time/secret-handling assumptions, document scope and dispositions. No unjustified security exceptions. Verify actual merged release manifest, exported components, runtime permissions, ABI ELF symbols/alignment, backup rules, release package name, debuggable false, source/license notices. Ensure build integrity and isolated release signing fail closed without production credentials.
4. Verify official Clevis interoperability, including active and retained generations, denied retired generation, malformed requests, pressure/timeout/closure and both reference engines. Physical Android tests must cover service foreground/locked-screen, notification stop, temporary and biometric revocation, network/permissions change, alternate ingress, boot restrictions and discovery scope.
5. Physical Pi 5 Trixie LUKS2 boot campaign on separately designated disposable storage only. Inspect topology and identify target before any destructive operation; independently verify fallback credential and recovery, preserve unrelated disks; validate boot with authorized phone, denied unavailable phone, manual fallback, network change and restart. Never infer physical LUKS boot from JWE decryption or host loopback. No real data migration in this campaign.
6. Document setup, privacy model, recovery/backup, loss of phone, key migration/retirement, OS-specific boot restrictions, supported network/address limits, emergency stop and source/license information. Explicit production signing/publication approval after acceptance, separate key; no automatic production release.

## Exit evidence

Trace every SRS FR/SR to exact reviewed code and test evidence; classify verified, fail, not run or justified nonapplicability. Require no unresolved high/critical findings within the defined threat model, exact successful CI on the candidate tree, applicable physical cases and verified release packaging. Do not reduce safety gates to meet iteration targets. The next coherent qualification is the 0.9 candidate, not a standalone documentation PR.


## Preliminary release runtime inventory (2026-11-29)
Add explicit Gradle collectReleaseRuntimeInventory task, resolved release artifacts with component identity, file SHA-256, deterministic order, no paths/secrets; pinned OpenSSL source candidate separately labelled, not a full SBOM or verified native inclusion. Unknown component types/missing artifacts fail. Current release placeholder unchanged. Gradle is unavailable in local runtime; task execution and synthetic manifest tests remain pending, no extra qualification launched. Integrate after release source promotion, actual APK audit and dependency verification. Main frozen 0.8 postmerge CI unaffected.


## 0.8 consolidated physical campaign — 2026-11-30

Maintainer reports 14 OK, 2 FAIL, 1 NOT RUN, including partial/reserved passes; see PHYSICAL_08_CAMPAIGN.md for all 17 cases and limitations. Automatic, temporary and biometric stability and rejected startup remain blocking; Clevis interoperability reported successful after configuration. Revocation substeps 7/8 and DNS-SD not performed; independent restoration/durability, separate API29 boot and actual Pi LUKS2 boot/fallback not established. Credential re-presentation deficient in rotation/retirement/restore; existing archive reauthentication is not an explicit fresh presentation. Physical causes remain unconfirmed. No production approval.


### Approved 0.9 to 1.0 sequence

1. Stabilize foreground startup, explicit refusal reasons, native owner/closure, automatic and bounded grants, credential confirmations; regression tests without relaxing network evidence or fail-closed behavior.
2. Complete professional Compose Material 3 Home / Keys / Settings / Activity navigation before 0.9 RC, dark anthracite and mint accent, coherent light theme, accessibility, actual service state, secure identity screens. Mandatory Wi-Fi restrictions are not toggles.
3. Finish onboarding, configurable 1s–15min grants, real monotonic countdown, scoped discovery, sanitized local diagnostics and request counters, pinned Clevis copying, notification stop.
4. Promote reviewed product sources to release, isolate debug diagnostics, audit packaged manifest, dependencies/SBOM/provider, documentation and backup-based migration between package IDs.
5. One grouped exact-tree milestone qualification and nonproduction signed 0.9 RC physical campaign; repeat all applicable 0.8 cases, missing substeps, stability and disposable Pi 5/Trixie LUKS2 boot/fallback. No real disk use.
6. Residual corrections and final regression; production signing/publication only with explicit approval. No planned 1.0 UI redesign.


### Stability closeout and first 0.9 dashboard increment (2026-11-30, develop)

Native health/revocation race: after a failed health check, require confirmed closure and recheck the original binding; a clean revoked binding can wait, an unchanged capability or hard native result is terminal even if the network changed. No owner/lease exception. Two JVM regression methods added. Host rebind test repeated on exact Git blob 7e4fa4ecea9747fcabf0018e19983afc05dea949, 2/2 passed locally. No Android SDK/Gradle, JNI or physical qualification.

Implement shared dark/light Material 3 theme inspired by maintainer's reference, four bottom destinations Home/Keys/Settings/Activity, rounded cards, live service status, emergency stop visible across tabs, actual endpoint and identity indication, mode confirmation, advisory monotonic deadline (one JVM regression), configurable 1–900s duration persisted for future grants, optional DNS-SD off per new Home composition, explicit boot and notification options, existing settings and permission actions, protected backup/rotation/retirement/restore activities unchanged, local bounded sanitized terminal reason journal with clipboard export, debug qualification controls collapsed on Activity. Correct diagnostic-only LAN-disabled wording. No fabricated network data. No new dependency. Release remains explicitly unavailable pending source promotion. Tab switching disposes local draft UI/confirmation; only explicitly dispatched transactions may complete; existing repository locks remain authoritative. No product runtime started by setup.

Partial implementation, not yet UI acceptance: first-use guidance not a complete assistant; request counters, actual network profile display, biometric grant handoff to initial network, secure native-screen styling, release separation and real UI tests remain. Deadline/biometric indication is display metadata, not a new authority. API29 background boot availability remains unverified. Full security and physical gates unchanged. No new CI/PR/APK or production signature.


### Product source-set promotion (2026-11-30, develop only)

Move product service, authorization, Compose dashboard, secure key workflows and storage to common sources; qualification loopback/Wi-Fi UI/diagnostics remain debug only behind variant hook. Release uses primary namespace only, no reset action or deletion implementation, no test-only direct rotate/export entry points; debug-only reset retains exact authenticated snapshot and the shared mutation lock. Test fixture helpers now rotate via freshly authenticated archive and exact expected snapshot, and export via exact public state. Secure activity protections and storage paths/AAD unchanged for debug; release has distinct package and requires explicit authenticated backup migration. Release identity action facade omits reset; no release placeholder. Native/product manifest and Gradle packaging not yet promoted in this commit, so not a buildable/qualified release checkpoint by itself; complete next increment. No new CI or signing.


### Product manifest and native packaging (2026-11-30, develop)

Promote common product permissions/components to main manifest; debug adds only loopback service. Explicit cleartext client policy false; no Android background location. Platform light/night themes align secure native Activities with Compose colors without changing FLAG_SECURE or credential handling. Release overlay removes optional AndroidX ProfileInstallReceiver benchmark command; actual contributed private startup provider/permissions still need audit from packaged manifest, no broad allowlist relaxation. References: https://developer.android.com/reference/androidx/profileinstaller/ProfileInstallReceiver and https://developer.android.com/topic/libraries/app-startup.

Shared Gradle runtime dependencies and license assets; native build compiles OpenSSL once per ABI and produces separate debug vs product ingress libraries. Product preprocessor excludes all three diagnostic JNI implementations and version script exports only BoundWifiNative_runNative; ELF alignment and export check fail closed for each ABI. Crypto binary identical between variants. Release remains unsigned; package io.github.majhaw.tangkey distinct from io.github.majhaw.tangkey.debug, no production key. Set versionCode 900, 0.9.0-dev, not RC or qualified. Full build, actual packaged manifest/dependency audit, tests and release behavior verification pending; no CI or signing.


### Current candidate qualification restriction
The implementation and CI audit are preliminary, version 0.9.0-dev. Do not distribute as RC or merge as qualified until exact-tree evidence, current dependency/provider review and remaining applicable checks succeed. See PHYSICAL_09_CAMPAIGN.md for draft grouped device procedure; fill exact signed candidate ID and digest only after qualification. Upstream OpenSSL 4.1.1 archive and pinned digest remain to verify before RC distribution.


### Nonproduction release test artifact path (develop, not executed)
After successful full packaging audit and Android debug instrumentation, archive the exact unsigned release APK, checksum and native audit binding in a separate qualification artifact. Require both new verify/upload steps in exact-tree proof and signer policy; add regression refusing proof when either is missing. Existing protected-main automatic test signer revalidates the same full source run for both artifacts; downloads and verifies release ZIP digest, exact members, bounded sizes, native audit/APK digest, package, nondebuggable flag, unsigned status, alignment and 0.9 dev/RC version. Sign only with existing dedicated nonproduction test key in the same isolated environment, no checkout or application code execution, no new secret scope; verify expected certificate, alignment and exact ZIP payload equality after v2/v3 signing. Separate test-only release artifact with source proof and digest, preserving existing debug artifact naming and upgrade certificate. Never use production credentials or publish a release. io.github.majhaw.tangkey test signature differs from future production: no in-place upgrade; independent encrypted backup/restore/fallback required before any migration. This is a prepared workflow, not evidence of signing, runtime equivalence or physical validation; all applicable security/OpenSSL gates must pass before merge triggers it. Fifth PR snapshot unchanged.
