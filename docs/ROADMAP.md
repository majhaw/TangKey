# Roadmap

Status labels distinguish merged experimental components from production qualification.

- [x] Merge baseline specifications and documentation.
- [x] Qualify the debug Android/Kotlin/Gradle toolchain on free standard GitHub Actions.
- [x] Implement and qualify the experimental P-521 / ES512 / ECMR core against reference tools; production provider review remains open.
- [x] Implement bounded Tang HTTP protocol and host Clevis/LUKS2 fixture; JDK and Netty interoperability qualified.
- [x] Implement experimental Android Keystore identity storage, fail-closed network authorization, session binding, lifecycle and persistent settings.
- [x] Qualify native loopback device binding diagnostic and debug reporting; physical loopback positive on API 36 arm64, API 29 emulator unavailable.
- [x] Integrate experimental foreground service loopback test (#19, 120 tests passed; recent Android permission/lifecycle gates still open).
- [x] CI optimization #23 merged; docs-only and exact-tree docs reuse validated live (8s / 34s). Full functional reuse confirmed in 15s.
- [x] Qualify Wi-Fi device/address bind-only diagnostic (#20 merged, 125 tests and positive physical result).
- [x] Positive physical bounded Wi-Fi TCP handshake (#25 merged after 139 tests; owner reports ACCEPTED_BOUND stage 0 errno 0).
- [x] Observe physical idle timeout (#25 owner reports TIMEOUT stage 0 errno 0; exact duration and external closure not independently measured).
- [x] Observe physical manual Stop cancellation (#25 owner reports CANCELLED_OR_CHANGED stage 0 errno 0; external closure and latency not independently measured).
- [x] Grouped #25 physical campaign: external closure after Stop/timeout/accept, background/lock cancellation, refusal without Wi-Fi and successful reconnection.
- [ ] Investigate active Wi-Fi-to-5G transition FAILED (diagnostic hardening qualified in #26; physical root cause pending). Total loss and controlled alternate-interface isolation unverified; then production ingress ownership/revocation and real protocol integration.
- [x] Qualify debug identity status/provisioning action boundary (#26 automated tests; UI/persistence on hardware pending).
- [x] Qualify local server settings action boundary (#26 automated tests; physical UI/persistence pending).
- [x] Qualify debug permissions and network readiness evaluator (#26 automated tests; physical permission and callback behavior pending).
- [ ] Complete grouped #26 physical campaign including Wi-Fi-to-5G, identity/settings and permission/readiness checks.
- [ ] Qualify volatile local activity history (implemented separately on develop, six tests pending).
- [ ] Qualify encrypted single-identity backup/restore repository boundary (develop, seven tests pending); design explicit file/credential handling and versioned rotation before enabling UI (proposal in KEY_LIFECYCLE.md).
- [x] Qualify isolated four-generation keyring and retained recovery / targeted advertisement (#27 CI).
- [x] Qualify authenticated V1-to-V2 keyring rotation and all-generation backup/restore (#27 CI; interruption/hardware pending).
- [x] Qualify reference Clevis/LUKS2 rotation continuity for both engines (#27 CI).
- [x] Qualify encrypted archive IO boundary and retained fingerprint display (#28 automated tests; actual provider pending).
- [ ] Implement explicit rotation/export UI and retirement gates after qualification.
- [ ] Implement production service, notifications, optional biometric approval, encrypted export/import UI and English UI.
- [ ] Qualify security, dependency provenance, SBOM, release packaging and hardware behavior.
- [ ] Validate physical Android and Raspberry Pi 5 / Trixie, actual LUKS boot and fallback.
- [ ] Isolated production signing and release only after acceptance and explicit approval.

No root, paid services or unqualified LAN recovery. See DEVELOPMENT_STATE.md and live issue #21 for current state; do not equate completed experimental tasks with release readiness.

- [ ] Investigate physical #26 stage 7 EINVAL on both Wi-Fi loss scenarios, retain failure evidence and verify closure/revocation.
- [ ] Improve foreground readiness status refresh, display Android API level and verified current AP identity locally; explicit trust selection, never automatic enrollment. Clarify hardware-backing indication.

- [x] Qualify callback-assisted TCP revocation, precise native operations and Wi-Fi draft action boundary (#28 automated tests).
- [ ] Confirm #28 physical corrections and readiness/closure via PHYSICAL_QUALIFICATION_28.md.

- [ ] Qualify backup workflow/action boundary (eight tests pending): verified archive, independent credential confirmation, public preview and explicit pristine restore. Secure actual UI and document picker still pending.

- [ ] Qualify debug secure export screen (four additional action tests pending), then implement authenticated restore UI and grouped physical provider/lifecycle campaign.
