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
