# WireGuard / Freebox physical qualification — targeted, disposable-data campaign

Status: signed candidate available, NOT executed. Candidate code: main 61fdddf93601c3d51a4f1c5dcba60309ddc4afba; tree 6d5b5d9382820ef03d989bc75f679c8a9b882058; PR #35 run 46407519670. Postmerge qualification run 46412862892 attempt 2 and automatic signer 46416557933 succeeded with exact-tree and certificate verification. Download only https://github.com/majhaw/TangKey/actions/runs/46416557933/artifacts/15376601966 (tangkey-test-signed; expires 2026-12-03T12:14:09Z). ZIP SHA-256: 1e94377a48b7c5e795a7488b8337735433c32bc1424179d2f0fdebd924399df5. Inside: TangKey-test-debug.apk, SHA256SUMS.txt, QUALIFICATION.txt, CERTIFICATE.txt. Expected qualification: run=46412862892, tree=6d5b5d9382820ef03d989bc75f679c8a9b882058, source_artifact=15377835524. Expected certificate SHA-256: 5c7ea0227c3d2851dfb3d65a31ae67a76e28c4e28e1b084d4d9a877e9f2fd56f. Connector cannot download binary archives; verify the downloaded ZIP and APK SHA-256 locally, record the APK digest from SHA256SUMS.txt, and check certificate using apksigner if available. Version 0.9.0-dev-debug / versionCode 900. Do not uninstall existing installation if an in-place update fails; preserve identity and report the error. Do not replace a release installation with the debug variant; preserve existing identity and use an independently recoverable test identity. No production keys, disk modification, root or public port exposure. This is not final LUKS2 boot acceptance.

## Prerequisites

- Android 13+ (reference Android 16), existing WireGuard tunnel to Freebox, Raspberry Pi with stock Clevis and Python 3, TCP reachability to be determined. Existing owner-reported ping is ICMP evidence only.
- Use a test identity, verified independent backup if preserving an existing identity, and the nonproduction signed debug APK. Keep notification permission available. No Wi-Fi location grant is required for VPN mode.
- Save one exact VPN profile in Settings: VPN local IPv4 address (phone's WireGuard address without prefix) and Allowed VPN client IPv4 addresses (actual Pi source IPv4 as received at phone, one per line). Retain existing Wi-Fi settings. Never add broad address ranges or change Freebox routing merely to make a test pass. If NAT is suspected, diagnose actual routing before changing the profile.
- Use the script interop-tests/physical-smoke.py at the candidate commit (not an unreviewed command). On Pi with a checkout of the repository containing the candidate source, run:
  ```sh
  python3 interop-tests/physical-smoke.py --duration 600 --interval 15
  ```
  Paste the exact text from Home > Copy Clevis command at the prompt. Do not paste or execute a LUKS binding template. No data is written to disk by this test helper; it checks disposable plaintext in memory. Report the sanitized JSON, not the pasted configuration.

## Campaign

| ID | Procedure and expected evidence |
|---|---|
| V01 | Connect WireGuard, choose Home > VPN automatic, verify the displayed interface, local address and allowed clients, then Enable VPN test recovery. Expect Server active and Confirmed VPN session · exact interface, with the tunnel endpoint. Run the 600-second smoke script; lock the phone during observation. PASS: JSON status PASS and uninterrupted recovery, no crash or unexpected stop. If review or bind fails, capture the exact nonsecret service message/native stage and errno; stop dependent tests and report them NOT RUN. Ping alone is not PASS. |
| V02 | While in the same automatic session after V01, disconnect WireGuard. Expect recovery stopped; reconnect the same tunnel without approving anything. Expect no automatic restart. From Pi, using the exact previously working endpoint, attempt a bounded GET /adv (curl --noproxy '*' --connect-timeout 3 --max-time 5 --silent --show-error --output /dev/null --write-out '%{http_code}\\n' 'http://PHONE_VPN_IPV4:PORT/adv', substituting the previous address and port). Expect no server response after the tunnel is restored, before confirmation. A network failure alone before reconnection does not prove closure. Confirm VPN automatic again and repeat the smoke script with --duration 10 --interval 5 to establish a positive control on the same route; use Stop server immediately at the end. PASS: terminal state, no HTTP response after reconnect without consent, fresh confirmation restores successful Clevis, stop succeeds. |
| V03 | With WireGuard still active, choose VPN temporary using a practical short configured duration (e.g. 30 seconds). Confirm and run the smoke helper with --duration 10 --interval 5 while still inside the authorized period. Wait for the timer to end without changing networks. Expect expiration, no further HTTP response using the same bounded GET /adv check. Then choose VPN biometric and cancel the prompt; expect no activation. Repeat with successful strong biometric approval and verify a short disposable exchange before expiration or explicit Stop. Report each subcase separately; if strong biometric is unavailable, mark that subcase INCONCLUSIVE. |
| V04 | Optional when available: while a confirmed VPN session serves the allowed Pi (positive control), attempt GET /adv from a different reachable, non-allowlisted private client on the tunnel, or to the phone's Wi-Fi address from a known reachable local path. Expect no HTTP response from TangKey. Do not expose the port publicly, spoof addresses, bypass permissions or change network topology. A route that cannot reach the target independently is INCONCLUSIVE for interface isolation, not PASS. Confirm allowed Pi still succeeds; stop the server. |
| V05 | Shared transport regression: when physically connected to an already trusted Wi-Fi with VPN disconnected, choose ordinary Wi-Fi Automatic, perform one short pinned smoke run, stop, and restart on the same port; perform a second short smoke run. PASS: both succeed, no bind collision or unexpected activation. If no trusted Wi-Fi physically available, defer this case. No repeat of unrelated identity, theme or navigation checks for the VPN change. |

Stop if an unexpected client is served, a grant survives observed VPN disconnection, or a closure failure is reported. Do not use real disks. For each case report PASS, FAIL, INCONCLUSIVE or NOT RUN and the exact observed reason. The smoke test is an end-to-end functional observation, not cryptographic client authentication or proof against all alternate ingress. The final disposable LUKS2 boot/fallback campaign remains separately mandatory; do not perform it as part of these steps.

## Report template

- Signed debug artifact ID and APK SHA-256 (from manifest); Android API.
- V01: status, sanitized JSON, terminal message if any.
- V02: disconnect/reconnect status, bounded GET result, fresh positive-control JSON.
- V03: temporary, expiry, biometric cancellation, biometric success separately.
- V04: path type and outcome, or INCONCLUSIVE/NOT RUN.
- V05: short runs and rebind outcome, or NOT RUN.
- Unexpected crashes, closure errors or other anomalies, without addresses, credentials, full copied Clevis commands or private keys.
