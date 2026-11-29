# Decision log

Each entry records scope, rationale, status and unresolved consequences. Append or explicitly supersede entries; retain history.

| ID | Decision | Rationale / status |
|---|---|---|
| D-001 | Kotlin/Compose, Android minimum API 29, compile/target API 37 baseline, GPL-3.0-only independent implementation | Native app, no root or embedded Linux. Toolchain versions pinned; compatibility reviewed before upgrades. |
| D-002 | Official Tang, Clevis, JOSE and standards as references; OpenSSL experimental native P-521 ECMR, ES512 | No custom crypto; reference interoperability passed, final provider/security review pending. |
| D-003 | Fail-closed Wi-Fi policy: exact SSID/BSSID, directly connected private IPv4, optional allowlist; explicit temporary grants and generation revocation | Network identifiers are not cryptographic client identity. Default disabled; no restore of active mode or grant. |
| D-004 | Netty 4.2.21.Final candidate, IPv4 loopback, bounded HTTP and worker execution | Host and API 29 loopback qualified. Native work may outlive interruption. Production dependency and ingress review pending. |
| D-005 | Native SO_BINDTODEVICE investigation, no privilege escalation or hidden APIs | API 29 emulator EPERM; owner API 36 arm64 loopback success. Bind-only and real ingress negative tests required; never infer Wi-Fi isolation from loopback. Unsupported devices remain fail closed. |
| D-006 | Debug-only connectedDevice foreground service candidate with dummy loopback listener | PR #19; actual LAN interaction, recent Android permissions, notification visibility and production lifecycle remain pending. |
| D-007 | Persistent settings in credential-protected no-backup storage, AtomicFile and bounded canonical record | SHA-256 is corruption detection, not authentication or rollback protection. No keys, modes or grants in settings. |
| D-008 | Standing maintainer approval for reviewed, successful PR merges without per-PR confirmation | Explicit instruction supersedes earlier individual merge approval. Existing branch protections remain, no blind merging, no paid services; production release requires explicit approval. |
| D-009 | Durable handoff after every development cycle | Maintainer requested this on 2026-11-29. Versioned snapshots in main/PRs, live issue #21 independent of CI; mandatory CI checks for snapshot change. French conversation, English repo; no Work proposals. No private device screenshots or identifiers. |

Do not change security requirements silently; document and escalate material product/security tradeoffs to the maintainer.

D-005 follow-up (2026-11-29): positive owner Wi-Fi bind-only diagnostic supports continuing native interface-bound dummy-listener qualification. It does not authorize LAN recovery or remove the negative ingress and revocation gates.

D-010 (2026-11-29): maintainer requested CI optimization. Keep mandatory build-debug and strict base policy. Allowlist only ordinary documentation; full suite for all code, infrastructure and unknown changes. Reuse only actual exact-tree, same-repository, pre-merge successful PR qualification; any uncertainty runs full. Weekly/manual full qualification. Gradle dependency cache only, no test-output/native cache. Finer code profiles deferred until safe dependency mapping. Prefer one dependent functional PR at a time. See CI_OPTIMIZATION.md.

D-011 (2026-11-29): maintainer explicitly prioritizes development speed and reduction of repository checks. Batch coherent changes, combine documentation with functional PRs, avoid duplicate polling and logs, record compact checkpoint once per cycle. Preserve mandatory CI/security gates and protected main; no change to production release approval.

D-012 (2026-11-29): debug-only single-owner, 30-second Wi-Fi TCP handshake probe, no application bytes or recovery. User start, local private endpoint, interface and child readback, subnet validation, observed candidate/cancellation checks, explicit stop and foreground lifecycle cancellation. No atomic network revocation claim; actual ingress and negative route tests remain mandatory.

D-013 (2026-11-29): maintainer approved permanent develop branch, direct routine commits and qualification by coherent milestones. Supersedes per-change PR policy. Keep main default/protected and use frozen snapshot branches, exact-head full CI for code, squash merge and non-destructive develop reconciliation. Maintain current docs on develop and live issue #21 each cycle; no routine develop push CI. No reduced product/security qualification or production release authorization.

D-014 (2026-11-29): debug identity UI offers read-only state and explicit confirmed first initialization; rechecks repository state and relies on store's serialized durable guard. Exposes only public thumbprints and AES wrapping hardware-backing report, no automatic repair/reset or network recovery. No real disk binding; UI and physical lifecycle qualification pending. Developed independently of frozen Wi-Fi milestone.

D-015 (2026-11-29): debug-only local server settings editor for port, exact Wi-Fi profiles and optional private IPv4 client allowlist. Strict bounded parsing, no DNS, explicit confirmation, compare-and-save under existing single-process store lock against complete canonical snapshot. Unavailable/stale settings fail closed; no automatic reset or policy activation. Actual runtime permission and production integration separate.

D-016 (2026-11-29): batch physical campaigns, not individual test requests/commits. Active Wi-Fi-to-5G FAILED remains an anomaly without detailed error. 5G-only NO_ELIGIBLE_WIFI is correct refusal, not proof of simultaneous-interface isolation. Preserve native failure and observed revocation separately; expose failure origin and surface close errors on cancellation/timeout. No waiver or proven root cause.

D-017 (2026-11-29): debug-only explicit foreground permission UI and one-shot read-only readiness check. Require existing monitor permissions and corroborated Wi-Fi, saved profile/client constraints and available identity. Apply settings only to ephemeral disabled policy; no mode selection, socket, or server. Cancel on Activity pause and close monitor. No authorization or production readiness claim.

D-018 (2026-11-29): bounded volatile diagnostic activity history, fixed action/status enum values only, no identifiers, endpoints, keys, raw request/response or arbitrary strings. In-memory 64-entry history, relative monotonic time and user clear. Completed observed UI actions only; not persistent, not forensic or an authorization source. Separate develop work while #26 qualifies.

D-019 (2026-11-29): experimental single-identity backup envelope uses standard JCA AES-256-GCM, fresh random 32-byte independent recovery credential per export, random 96-bit IV, authenticated version/domain, fixed bounded size, validated full key pairs before restore. No password KDF or weak caller-selected export key. Caller owns credential and clears it; JVM/provider copies cannot be reliably zeroized. Restore only pristine store after confirmation, rewrap with fresh Keystore key, durable marker before write; reject corrupt or initialized targets. No UI/files, destructive repair, rotation, real disk use or claimed backup interoperability. Future UI must separate credential/archive, warn of cloning and verify restore; retain offline LUKS fallback.

D-020 (2026-11-29): rotation design gate: preserve old recovery keys while hiding from default advertisements; explicit old-signing-kid semantics require reference tests. Use a bounded authenticated keyring, atomic migration and no automatic retirement. Future backups include every retained generation, no silently lossy active-only export. KEY_LIFECYCLE.md is a proposal, not implemented behavior.

D-021 (2026-11-29): isolated versioned keyring plaintext codec, 4 generations maximum (active first), exact size/version/count validation, globally unique role thumbprints, no retirement or mutation in place. Rotation preserves every prior pair byte-for-byte; capacity failure does not generate or delete keys. Active advertisement payload excludes retained keys; explicit retained signing kid adds its signature to active signature on identical payload, consistent with reference Tang tests/keys.c. SHA-256 route subset unchanged. No durable migration, UI, real recovery or full reference rotation qualification yet.
