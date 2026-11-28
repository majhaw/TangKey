# Architecture

Status: proposed; implementation choices must be reviewed against requirements and official references.

## Modules

- tang-core: pure Kotlin/JVM protocol models, strict JWK parsing, provider adapter, thumbprints, ES512 and ECMR.
- tang-server: bounded HTTP transport and routing; invokes a policy gate before recovery. No Android dependencies.
- security: platform-neutral authorization policy, key repository interfaces and injectable monotonic clock.
- android-app: Compose UI, Android Keystore adapter, atomic persistence, connectivity monitoring, foreground service and biometrics.
- interop-tests: official Tang, JOSE and Clevis compatibility checks in Debian 13.
- docs: requirements, protocol, threat model and test plan.

Dependencies point inward: Android integrates core, security and server; server depends on core and policy interfaces. The cryptographic provider is isolated behind a narrow adapter. No provider or HTTP engine is selected until compatibility, licensing, resource limits and side-channel review.

## Recovery sequence

1. Accept connection on authorized interface, apply resource bounds.
2. Validate HTTP route and public JWK.
3. Check current network, authorization, key availability and rate limits.
4. Execute ECMR using the selected exchange key.
5. Recheck policy before emitting the response; discard result if policy changed.
6. Return only protocol-required public material; log minimal local outcome metadata.

## Key lifecycle

Distinguish first initialization from loss/corruption of an existing identity. Encrypt key records with a non-exportable Android Keystore AES key, write atomically, exclude from backup, and load plaintext only when needed. Retain retired exchange keys for existing bindings until explicit retirement. Separate public metadata from private records.

## Android lifecycle

Use an appropriate foreground service and explicit startup/stop controls; default disabled until provisioning and policy setup. Re-evaluate connectivity on changes. Boot startup is conditional on OS permissions, user unlock and foreground-service restrictions. A biometric mode is optional and cannot be assumed to work with unattended boot.

## Build and release

Pure JVM tests run on Linux. Android build and compatible instrumentation use standard GitHub-hosted runners. The first milestone is a minimal clearly labeled debug APK; production signing and releases are separate gated workflows. No paid runner or private cloud runtime.
