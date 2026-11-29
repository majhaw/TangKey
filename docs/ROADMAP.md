# Roadmap

Status labels distinguish merged experimental components from production qualification.

- [x] Merge baseline specifications and documentation.
- [x] Qualify the debug Android/Kotlin/Gradle toolchain on free standard GitHub Actions.
- [x] Implement and qualify the experimental P-521 / ES512 / ECMR core against reference tools; production provider review remains open.
- [x] Implement bounded Tang HTTP protocol and host Clevis/LUKS2 fixture; JDK and Netty interoperability qualified.
- [x] Implement experimental Android Keystore identity storage, fail-closed network authorization, session binding, lifecycle and persistent settings.
- [x] Qualify native loopback device binding diagnostic and debug reporting; physical loopback positive on API 36 arm64, API 29 emulator unavailable.
- [x] Integrate experimental foreground service loopback test (#19, 120 tests passed; recent Android permission/lifecycle gates still open).
- [ ] CI optimization #23 merged after full qualification (128 total tests); verify docs-only and exact-tree reuse live and measure gains.
- [ ] Qualify actual Wi-Fi device/address binding without listen (#20, 125 tests passed; physical bind-only positive; synchronize after CI evidence PR).
- [ ] Qualify bounded dummy LAN listener, positive/negative interface ingress, descriptor ownership, network revocation and closure, then integrate actual protocol and identity.
- [ ] Implement production service, permissions, notifications, optional biometric approval, key rotation, encrypted export/import and English UI.
- [ ] Qualify security, dependency provenance, SBOM, release packaging and hardware behavior.
- [ ] Validate physical Android and Raspberry Pi 5 / Trixie, actual LUKS boot and fallback.
- [ ] Isolated production signing and release only after acceptance and explicit approval.

No root, paid services or unqualified LAN recovery. See DEVELOPMENT_STATE.md and live issue #21 for current state; do not equate completed experimental tasks with release readiness.
