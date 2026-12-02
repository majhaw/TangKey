# TangKey — Software Requirements Specification

Version 0.1.0 | Status: initial design baseline | License: GPL-3.0-only

## Scope

TangKey shall be a standalone Android server implementing Tang for network-bound disk encryption with the official Clevis client. The reference target is Raspberry Pi 5 running Raspberry Pi OS / Debian 13 (Trixie) with LUKS2. No root, Termux, embedded Linux, telemetry or cloud service shall be required. All UI strings, code documentation and project documentation shall be in English.

## Technical baseline

Kotlin, Jetpack Compose, Gradle Kotlin DSL, Android Keystore-backed AES-256-GCM wrapping, P-521/ES512/ECMR subject to reference interoperability verification, TCP 9090 by default and configurable from 1024 through 65535. Android 10 (API 29) is a proposed minimum; target SDK and toolchain versions must be validated before implementation. Application ID: io.github.majhaw.tangkey (proposed). Use only free standard runners on a public GitHub repository. No paid GitHub services or Codex required.

## Functional requirements

| ID | Requirement |
|---|---|
| FR-101 | Implement GET /adv, GET /adv/{kid}, POST /rec/{kid} in accordance with the reference implementation. |
| FR-102 | Publish signed public JWK sets and RFC 7638 thumbprints; verify reference compatibility before release. |
| FR-103 | Implement ECMR recovery compatible with unmodified Clevis. |
| FR-104 | Display a Clevis binding command including a verified SHA-256 signing thumbprint and current URL. |
| FR-201 | Generate distinct signing and exchange keys using a secure RNG; initialize automatically only within first-use setup after Android unlock and after offering prior import. Persist identity across restarts; initialization shall not authorize or start Recovery. |
| FR-202 | Protect private keys using authenticated encryption backed by Android Keystore. |
| FR-203 | Never silently replace missing or corrupted initialized keys; preserve lifecycle history distinguishing fresh storage from intentionally deleted or previously initialized identity. Allow separately confirmed explicit whole-identity deletion while Recovery is stopped; no automatic regeneration after deletion. |
| FR-204 | Display public key fingerprints; rotate retaining old recovery keys, explicitly select an existing active generation, or delete a generation with an explicit successor when necessary; allow confirmed deletion of the whole identity without removing settings. Block mutations while Recovery owns the identity. |
| FR-205 | Provide explicit encrypted export/import with independent recovery credentials, explicit clipboard or separate verified file export and warnings about cloning identity; authenticate and confirm replacement of an existing readable identity against the exact archive and current identity. |
| FR-301 | Configurable port 1024–65535; default 9090; detect bind errors and warn before URL changes. |
| FR-302 | Bind to authorized network addresses only; re-evaluate policy on connectivity changes and each recovery. |
| FR-303 | Configure trusted Wi-Fi profiles and optional client IP filters; neither is cryptographic identity. |
| FR-304 | Optional DNS-SD/mDNS discovery, disabled by default; validate Clevis resolution separately. |
| FR-305 | Support explicitly authorized existing Android VPN tunnels (initial reference WireGuard via Freebox), private IPv4 including /32 and exact client allowlist, with standard unmodified Clevis; revoke on observed session loss/change. No implicit VPN trust or Wi-Fi fallback. |
| FR-401 | Disabled mode denies recovery; automatic mode permits recovery on trusted networks only. |
| FR-402 | Temporary authorization expires against a monotonic clock; revoke authorization on restart or network change. |
| FR-403 | Optional biometric approval grants explicit bounded authorization; no claim of individual disk identity. |
| FR-501 | Operate independently of the UI using an Android-compliant foreground service with persistent notification and emergency stop. |
| FR-502 | Support locked-screen operation and optional restart after boot when platform rules permit; no promise of pre-first-unlock operation. |
| FR-503 | Suspend or stop on policy failure, permissions loss, unauthorized network or inaccessible keys. |
| FR-601 | English Home/Settings/Activity dashboard, advanced key management and the permanent Backup & restore entry in Settings, direct first-use import, section-aware return navigation, consistent generation labels and capacity feedback, terminal mutation confirmation, global screenshot and read-only interface text-copy blocking by default with shared volatile strong-biometric opt-in independent of Recovery, network policy, authorization, local activity log, diagnostics and license screen. No persistent backup availability or verification-status indicator. |

## Security requirements

| ID | Requirement |
|---|---|
| SR-101 | Established cryptographic provider; no custom primitive implementation. Review secret-scalar multiplication side-channel properties. |
| SR-102 | Strict public JWK parser; canonical coordinate lengths, field range, valid non-infinity points, expected curve and algorithms; reject private fields. |
| SR-103 | No private key material in protocol responses, logs, preferences or temporary files. |
| SR-201 | AEAD-encrypted key records with unique nonces, versioned format and atomic persistence. Prefer hardware-backed wrapping keys where supported. |
| SR-202 | Explicitly exclude private secrets from platform backup and device transfer. |
| SR-203 | Fail closed on key corruption; minimize plaintext key lifetime, acknowledge JVM zeroization limits. |
| SR-301 | Bound request body, header sizes where supported, connections, concurrency, execution time and rate; test against reference clients. |
| SR-302 | Strict method, path, JSON and content-type handling consistent with official clients; controlled errors. |
| SR-401 | Minimal Android permissions, no analytics, ads, tracking or unsolicited external traffic. |
| SR-402 | Recovery denied on unknown or invalid security policy; authorization checked at execution, including concurrent policy changes. |
| SR-403 | VPN recovery requires exclusive verified interface ingress, explicit session consent unless a reliable stronger identity mechanism is established, corroborated routes, exact socket endpoints and fail-closed revocation. IP selectors alone are not authentication. |
| SR-601 | Pin build tools and action commits, verify dependency integrity, scan dependencies, produce SBOM. |
| SR-602 | Release signing fails closed without production credentials; debug APKs are explicitly labeled non-production. |
| SR-603 | Release workflows isolated from untrusted PRs and secrets never committed. |

## Acceptance

Production release requires passing reference interoperability, automated security tests, dependency review, APK signature verification, documented recovery procedures, and physical-device validation on Android and Raspberry Pi OS Trixie. No unresolved high/critical findings within the defined threat model. See TEST_PLAN.md.

## Non-goals and limitations

Tang does not authenticate clients or enforce continuous phone presence after unlock. A party with Clevis metadata and access to an authorized server may retain the recovered secret. A compromised unlocked Linux or Android system is outside strong protection guarantees. Keystore wrapping does not make decrypted ECMR scalars non-exportable while in process memory.
