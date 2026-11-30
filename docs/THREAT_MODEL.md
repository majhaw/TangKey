# Threat model

Status: initial baseline; review before implementation and release.

## Assets and trust boundaries

Assets: Tang signing and exchange private keys, LUKS recovery capability, server identity, release signing key and user authorization policy. Boundaries: Android app sandbox and Keystore, local network, Linux Clevis client and CI/release infrastructure. The network is not inherently trusted.

| Threat | Control | Residual risk |
|---|---|---|
| Theft of encrypted disk or powered-off Pi | LUKS and unavailable Tang recovery | Recovery possible if attacker has authorized network access or retained secret |
| Android app-data extraction or backup | AEAD wrapping, Keystore, backup exclusions | Privileged runtime compromise can expose decrypted keys |
| Server impersonation at enrollment | Verify signing thumbprint out of band | User can ignore fingerprint |
| Unauthorized recovery | Network restrictions, optional authorization | Standard Tang has no client authentication; IP/SSID/BSSID can be spoofed |
| Malformed points and JSON | Strict input validation and reference vectors | Provider and parser bugs |
| CPU/memory/socket exhaustion | Bounded work, timeouts, quotas | Network flooding cannot be eliminated |
| Secret-scalar timing leakage | Provider evaluation and empirical tests | No claim of constant-time behavior without evidence |
| Key loss or rotation | Atomic records, explicit errors, encrypted export, retain old keys | Lost credentials or backups can require LUKS passphrase |
| Supply-chain or APK tampering | Reviewed pinned dependencies, isolated signing, checksums | Compromised maintainer or build infrastructure |
| Compromised unlocked Linux | Outside protection scope | Plaintext data may be accessible |
| Rogue network or policy race | Bind only permitted addresses, per-request checks, revoke on changes | Network labels are not cryptographic identities |

## Security assumptions

Keep a separate tested LUKS recovery passphrase. An authorized recovery party may retain the secret and unlock offline later. Tang does not relock disks when the phone leaves. Android Keystore wrapping mitigates extraction at rest, not hostile code executing within the unlocked application. No direct exposure to the public Internet is intended.

## Security review gates

Review protocol correctness and scalar multiplication before selecting a provider; inspect Android merged manifest and backup rules; test fail-closed behavior, network changes and bounded processing; review build signatures and dependency provenance. Treat unverified assumptions as open risks.


### Wi-Fi duplicate handling, grant termination and exact-port rebind (2026-11-30, develop)

On API31+ only, complete positive callback evidence with identical handle, eligible transport, nonredacted SSID/BSSID, exact interface/private IPv4/prefix and unblocked status may retain its epoch for duplicate capabilities/link/blocked callbacks. Every available/lost event, real change, negative or incomplete observation, legacy API29/30 callback and inconsistent live read still invalidates. Atomic no-op CAS preserves ordering against changed state; every probe still independently verifies live evidence. Never infer continuity across loss/reconnection, and never re-arm a revoked grant. API31+ callbacks are ordered by Android, but projections cannot prove invisible same-label transitions or permission flaps between observations; retain explicit physical validation, and revert if hidden-transition behavior is unsafe. No claim that this is the cause of the reported interruptions. Official references: https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback ; https://developer.android.com/develop/connectivity/network-ops/reading-network-state.

Temporary authorization records first observed termination (expired, network/evidence changed, invalid monotonic clock, explicit revocation), clears it only when a fresh grant succeeds; diagnostic only, no extension or restoration. If loss is observed before expiry the reason is network change, not a claim about unobserved ordering. Tests cover repeated modern duplicates through 299999ms and exact 300000ms expiry, changed-and-restored callbacks without intervening probes, legacy conservative epochs, same-handle availability, concurrent probe, live read failure and sticky termination reasons.

Native LAN listener enables/readbacks SO_REUSEADDR before exact bind and rechecks SO_BINDTODEVICE after bind; stage 26 reports option failure. No SO_REUSEPORT, wildcard, cross-interface fallback, change to ownership or exception to closure proof. Host Linux loopback experiment observed concurrent bind denied both with and without reuse, orderly close followed by same-port bind fails EADDRINUSE without reuse and succeeds with reuse. Reproducible test_rebind.py provided; this is not Android device or JNI qualification. Linux semantics: https://man7.org/linux/man-pages/man7/socket.7.html. Physical tests must include repeated real Clevis TCP exchanges and same-port restart, active port collision, Wi-Fi/alternate ingress and closure, no temporary resurrection, legacy behavior; first upgraded listener may still collide with old non-reuse TIME_WAIT sockets. No routine CI or APK; Kotlin/Android tests not yet executed. No production authorization.


### Temporary start handoff (2026-11-30, develop)

Visible temporary/biometric authorization prepares one live network monitor before dispatch/prompt; the service receives a single-use, five-second, in-process ticket owning that same monitor and expected WifiLink, not an intent-only grant. Cancellation closes observation; ticket expiry or replacement closes resources. Service still promotes foreground, reserves lease, rereads settings/identity and compares the original epoch during grant creation; changed/lost/reconnected observations cannot authorize another observed network. No renewal or persisted authorization. Legacy conservative callbacks may refuse a handoff; physical validation required. One JVM regression and two ticket instrumentation tests added, unexecuted. No new CI or signing.

### Product source-set promotion (2026-11-30, develop only)

Move product service, authorization, Compose dashboard, secure key workflows and storage to common sources; qualification loopback/Wi-Fi UI/diagnostics remain debug only behind variant hook. Release uses primary namespace only, no reset action or deletion implementation, no test-only direct rotate/export entry points; debug-only reset retains exact authenticated snapshot and the shared mutation lock. Test fixture helpers now rotate via freshly authenticated archive and exact expected snapshot, and export via exact public state. Secure activity protections and storage paths/AAD unchanged for debug; release has distinct package and requires explicit authenticated backup migration. Release identity action facade omits reset; no release placeholder. Native/product manifest and Gradle packaging not yet promoted in this commit, so not a buildable/qualified release checkpoint by itself; complete next increment. No new CI or signing.


### Foreground Wi-Fi review and dashboard instrumentation robustness (develop only)
While #33 remains frozen, move temporary/biometric Wi-Fi observation before the user confirmation dialog. Display the actual observed SSID/BSSID, hold the same monitor and epoch through confirmation, then dispatch the one-use ticket; service still validates current configured trust, original epoch, foreground prerequisites and deadline. No grant is created by the observation itself. Cancel/leave/pause closes the monitor; stale cancelled preparation cannot clear a new job. Refuse dispatch if service no longer idle. Add a stable visible Home heading and assert it rather than an off-screen recovery-mode label in instrumentation. Existing policy grant-handoff regressions and physical transition cases apply; new integration not yet executed. No production action.

### External VPN trust boundary — candidate (2026-11-30)
A third-party VPN cannot be authenticated by network handle, tun interface, IP, route table, installed package or Android transport flag. Another tunnel can reuse all these selectors; Android restricts VPN owner UID disclosure. Explicit review per observed session is the proposed conservative boundary, not proof of cryptographic peer identity. Do not inherit consent across observed reconnect, route/capability change, blocked/permission loss, process death or observation gaps. Exact private client allowlist required, never broad default trust; IP filtering is not client authentication. Native device and accepted socket peer/local readback remain mandatory. WireGuard peer/AllowedIPs configuration, routing and host security remain external trust assumptions. Callback delivery/live reads cannot prove atomic revocation or detect invisible transitions. No auto-start on VPN boot, mDNS, alternate path or production activation yet. See VPN_TRUST.md.

### Physical diagnostic and targeted VPN telemetry stabilization candidate
Maintainer supplied sanitized journal for signed artifact 15376601966: three VPN_SESSION_ENDED (native none), three USER_OR_SYSTEM_STOP, zero framed accepted/rejected HTTP requests. Confirms policy termination path, not specific Android event or proven TCP success. Correct excessive sensitivity to changing bandwidth and signal: when full NetworkCapabilities differs, allow continuity only if known telemetry changed and all public non-metric fields match (all capability flags, transport bits, owner UID as exposed, specifier, transportInfo, enterprise/subscription IDs). Unknown opaque-only mismatch still denies. No hidden APIs; residual: simultaneous hidden-field change with metric delta cannot be individually distinguished, because public SDK does not expose all fields. This is a deliberate narrow correction to observed-session comparison, not authentication of peer/tunnel. Retain exact network, link addresses, all routes, blocked state, eligibility, permissions and native ingress; all nonmetric public changes and availability/loss events revoke even if restored; no grace, automatic reconnect or Wi-Fi fallback. Security epoch distinguishes benign interleaving callbacks from real changes and live read checks latest callback again. Public SDK docs https://developer.android.com/reference/android/net/NetworkCapabilities ; AOSP equality includes opaque fields and metrics https://android.googlesource.com/platform/packages/modules/Connectivity/+/66c27c18a/framework/src/android/net/NetworkCapabilities.java . Three new JVM tests incl 600 synthetic metric transitions and terminal loss, no actual tunnel or Android runtime yet. Physical failure not resolved until real candidate evidence. No production change.
