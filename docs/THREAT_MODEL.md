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
