# Verification plan

Status: incremental qualification; the required build-debug CI records executed tests and reference package versions. See GitHub Actions for actual results.

| Area | Required evidence |
|---|---|
| Build | Clean Gradle build on a free standard Linux runner; labeled debug APK artifact, checksum |
| Core | Known-answer tests from reference JOSE, canonical thumbprints, ES512 signatures, ECMR round trips |
| Invalid inputs | Wrong curve, out-of-range coordinates, invalid point, infinity, private field, malformed JSON, duplicate members and oversized payload rejection |
| HTTP | Endpoint/method/error compatibility; body/header bounds, timeouts, concurrency and rate-limit tests |
| Clevis | Official Clevis encrypt/decrypt, pinned LUKS2 binding, recovered keyslot verification and offline fallback using a disposable regular file on Debian 13; actual device-mapper activation and physical boot remain separate gates |
| Key storage | Encryption, nonce handling, tamper rejection, interrupted persistence, missing keys, migration exclusions, identity persistence |
| Policy | Disabled/automatic/temporary/biometric behavior; policy races, network changes, permission loss, expiry |
| Android | Merged manifest review, instrumentation, foreground service, reboot, locked screen, Doze, Wi-Fi reconnection |
| Supply chain | Dependency integrity, vulnerability scanning, SBOM, release signing and checksum verification |
| Physical validation | Real Android device and Raspberry Pi 5/Trixie; repeat boot unlock, fallback passphrase and recovery |

Automated jobs must report missing prerequisites as a failure for required release checks, not silently skip them. Use disposable data and no production secrets. The initial debug APK validates the build chain only, not security or protocol readiness.

The debug identity qualification runs nine instrumented tests for rejection of a Direct Boot context, explicit provisioning, repository reopening, ciphertext format, non-exportable wrapping key, tamper rejection, missing record, missing alias, interrupted initialization, invalid record length and signing/recovery with persisted identity. Reopening a repository instance is not equivalent to process death, reboot or physical hardware validation. Backup and device-transfer exclusions must be checked on the final release manifest and actual devices.
