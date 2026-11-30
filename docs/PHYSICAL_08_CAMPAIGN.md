# 0.8 grouped physical campaign — recipe and reported results

Do not start until the exact milestone PR is merged after successful full CI, automatic signing succeeds, the downloaded signed APK and certificate are independently checked and the maintainer receives the final artifact ID/hash and matching instructions. This is a single campaign, not permission to bind or modify any real disk.

## Prerequisites and preservation

- Android device with existing permanent-signed experimental TangKey. Preserve its data; record only public identity fingerprints and saved network settings locally. Upgrade in place; no uninstall or data clearing. Keep a separately stored and independently recoverable encrypted backup before any key mutation.
- Private trusted Wi-Fi with a separate Clevis client (prefer Raspberry Pi 5 on Trixie). Local test string only; no block devices, real disk, boot-volume configuration, router port forwarding or root on Android. Do not send private credentials, JWE payloads or personal Wi-Fi identifiers to the project.
- A separate Android profile/device or explicitly authorized disposable identity for destructive restore/reset and retirement tests. If unavailable, mark NOT RUN, never sacrifice the existing identity.
- Record Android version, target APK SHA-256 and certificate SHA-256, public fingerprints locally, and outcome OK / FAIL / NOT RUN / INCONCLUSIVE. Missing capability is not a successful test.

## Group A — update and identity

A1. Install signed 0.8 over prior permanent-signed APK, open application. PASS: update accepted without uninstall and both public keys/settings unchanged.
A2. Open secure identity backup; export all generations and independently store recovery credential. Verify current identity backup using clipboard and file separately. PASS: correct backup matches entire keyring; wrong key/different archive denied without mutation.
A3. With service stopped, authenticate full backup in rotation mode and cancel confirmation; PASS: fingerprints unchanged. Repeat with valid independently recovered backup and explicit acknowledgement on disposable identity. PASS: new active signing and exchange keys; all prior generations retained, no silent retirement.
A4. Export rotated complete V2 archive; on pristine disposable target restore via one supported credential path. PASS: active and retained fingerprints match; return to dashboard automatically reflects restored identity.
A5. On disposable identity only, retire one explicitly selected retained generation after all associated test clients migrated and verified backup/fallback. PASS: active/other retained unchanged, selected generation removed, prior external archive still recoverable. Attempt without acknowledgement or with wrong archive: no mutation.
A6. Reset cancel must preserve identity; actual reset only on expressly disposable identity with verified backup. Confirm reset removes active and retained keys, does not reset network preferences or external archives, does not generate new keys. Restore and return to dashboard, verify exact fingerprint equality. Force-stop/reopen: keys unchanged.

## Group B — service and actual protocol

B1. Save trusted Wi-Fi and port with recovery stopped. With mode disabled, remote client cannot recover. Start automatic recovery, confirm experimental use; PASS: status LISTENING on exact private IPv4 address, ongoing notification, pinned command reflects active signing fingerprint.
B2. From authorized on-link client, use the displayed clevis encrypt tang command (pipe a disposable literal string into stdin and redirect JWE to a locally named test file), then clevis decrypt from that file. PASS: same literal string, no disk binding. Use a deliberately different signing thumbprint: enrollment denied. Record only status, not JWE contents.
B3. While automatic service active, try to save changed settings or mutate primary identity. PASS: UI disables or repository rejects; original listener configuration and identity remain. Stop recovery and verify modification controls return.
B4. Lock screen while authorized; repeat test-string decrypt. PASS if authorized recovery remains accessible with notification and no permission loss; FAIL/INCONCLUSIVE according to OS behavior. Do not change Android power/permission policies solely to manufacture a pass.
B5. Tap notification Stop; attempt a fresh decrypt after stop. PASS: no successful recovery; status disabled, listening socket closed. Repeat with dashboard Stop. A client retaining previous plaintext is not evidence of new recovery.
B6. Start temporary recovery (5 minutes) and decrypt promptly. After expiry attempt a new decrypt. PASS: no new success; no grant survives restart. Wi-Fi loss/change revokes temporary grant; reconnect does not revive it.
B7. In automatic mode remove trusted Wi-Fi or required permission, switch to alternate ingress if available; test from untrusted path even while service was running. PASS: no new recovery via unauthorized path. Rejoin trusted Wi-Fi: only automatic mode may resume if monitor remains healthy; permission failure may require explicit restart. If alternate path cannot be tested, mark NOT RUN.
B8. Configure client filter for one actual client. PASS: allowed client can decrypt, unlisted on-link client cannot; empty enabled filter denies all. No claim IP/SSID/BSSID authenticates the client.
B9. If available on API30+, biometric mode: cancel prompt, confirm no grant; then strong biometric success and five-minute recovery. PASS: no stale callback grant after leaving UI, temporary expiry/revocation as in B6. Unsupported strong biometrics: NOT RUN.
B10. Optional DNS-SD off by default; enable only for verified Wi-Fi when supported on API33+. PASS: local discovery on that network with correct endpoint, withdrawal on stop (allow cache expiry); no claim of Clevis resolution without explicit test. Disable after test.
B11. Boot opt-in off: reboot and first unlock; PASS: no unexpected service. Opt-in only if desired; API29 may start automatic mode after first unlock if permissions allow, newer Android shows a restart reminder, temporary grants never restored. No promise of pre-first-unlock service.
B12. If A3 completed on disposable test identity, test previously encrypted disposable JWE after rotation, then new pinned encryption/decryption. PASS: old and new key generations recover until selected old generation is retired. After A5, old JWE for retired generation must fail, current JWE still recoverable. Keep fallback archive; never use an actual disk.

## Stop conditions

Stop the service immediately on unexpected successful recovery from denied path, unexpected identity change, inability to prove closure, signer mismatch, archive mismatch or unstable permission handling. Do not retry mutations blindly. Collect a single consolidated result report. Formal physical LUKS2 boot/fallback remains 0.9, requiring separate disposable storage and verified fallback before binding.


## 0.8 automatically signed candidate (2026-11-29)
Main 46310420264 attempt 2 job 141496269818 succeeded with exact full tree marker 83ce5a62d8c84fa215a5f177f489eb0aa39f7029, without dependency or source edits; earlier resolution failure root cause remains unknown. Automatic workflow_run 46311535443 attempt 1 select-source job 141498818800 and sign-test job 141498842127 succeeded, no manual dispatch. Source artifact 15330267182, signed artifact 15330286965 expires 2026-12-02T21:20:32Z. Downloaded ZIP digest e630358bdb9ef240edb0dcc46c0849498ab161b926a90cad5c6f2e03e9917dfb matches GitHub; ZIP CRCs, SHA256SUMS and QUALIFICATION checked, APK SHA256 145cc917e2cd727460567e0bf7f5836ce535ee21573c524d6435a910679deceb. CI apksigner reports v3 single RSA3072 signer, stable certificate SHA256 5c7ea0227c3d2851dfb3d65a31ae67a76e28c4e28e1b084d4d9a877e9f2fd56f. Independent local Python cryptography check on downloaded APK: parse v3 block, certificate DER hash, signer public key equality, algorithm 0x0103 RSA PKCS1 SHA256 signature over signed data and recomputed 1MiB chunked APK content digest including adjusted EOCD; all passed. This limited v3 check is not a second official apksigner run. No physical installation or runtime result yet. Upgrade in place without uninstall. Campaign should execute B1/B2 to create disposable old JWE before A3 if testing rotation; verify old and new JWE after A3 before A5, only retire after independent recovery/fallback and migration of test clients; negative retired-generation test after A5. No real disk operations. If lack of second client/profile prevents a test, NOT RUN; never infer a pass. The new targeted postmerge policy is still unqualified develop-only and did not contribute to this automatic signature. No further build/PR triggered.


## Consolidated maintainer-reported physical results (2026-11-30)

Candidate: 0.8.0-alpha-debug / versionCode 800, signed artifact 15330286965, main a6ae43c0109f99cf89cc21da96c7b3cec3b416db. Android 16/API36 from associated bug report; Raspberry Pi 5/Trixie with Clevis. Declared total: 14 OK, 2 FAIL, 1 NOT RUN. The following numbered items follow the maintainer's report, not the A/B recipe numbering. Results are owner-reported, not independently instrumented.

| # | Test | Reported result and limitations |
|---|---|---|
| 1 | Upgrade/data retention | OK; no loss reported |
| 2 | Backup and verification | OK; not proof of independent restoration or durable storage |
| 3 | Tang startup | OK after permissions/settings configuration; earlier crash and instability remain blockers |
| 4 | Clevis interoperability | OK; encryption/decryption and negative fingerprint reported, no command output supplied |
| 5 | Settings and identity protection | OK |
| 6 | Locked screen | OK; prolonged stability not demonstrated |
| 7 | Emergency stop | OK |
| 8 | Temporary authorization | FAIL; listener stopped before five minutes, Recovery disabled; other steps OK |
| 9 | Network revocation | Partial OK; steps 7 and 8 omitted; alternate ingress not established |
| 10 | IPv4 client filter | OK |
| 11 | Biometric authorization | FAIL; listener stopped before five minutes, Recovery disabled; other steps OK |
| 12 | Rotation | OK with reservation; credential not requested again at step 11 |
| 13 | Rotation compatibility | OK |
| 14 | Retained generation retirement | OK with reservation; credential not requested again at step 9 |
| 15 | Reset/restore/refresh | OK with reservation; credential not requested again at step 10 |
| 16 | DNS-SD/mDNS | NOT RUN; maintainer needs explicit procedure |
| 17 | Reboot/persistence | OK; separate API29/opt-in branches not established |

Automatic mode intermittently enters FAILED ("Recovery stopped or closure uncertain") while visible, immediately or after minutes; restart sometimes fails. Temporary and biometric modes stop prematurely. Missing-settings crash separately reported: previous API36 foreground-start timeout trace and missing-permission snapshot do not establish the same cause. Root cause of physical listener interruptions is unknown; redundant callback invalidation, revocation/open race, exact-port rebind/TIME_WAIT and uncertain closure are hypotheses only. No raw report or identifying network data retained. No full physical pass, real disk eligibility or release authorization.

DNS-SD retest: on Pi/Trixie install avahi-utils if needed (sudo apt install avahi-utils). On Android API33+ explicitly enable optional scoped discovery on verified Wi-Fi, start recovery, run avahi-browse -rt _http._tcp on Pi; verify TangKey service/port, then stop and check removal allowing for caching. Repeat with discovery off; no TangKey announcement expected. Discovery is not authentication and does not establish Clevis name resolution.
