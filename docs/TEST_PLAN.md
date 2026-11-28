# Verification plan

Status: planned; no tests executed and no APK built at this stage.

| Area | Required evidence |
|---|---|
| Build | Clean Gradle build on a free standard Linux runner; labeled debug APK artifact, checksum |
| Core | Known-answer tests from reference JOSE, canonical thumbprints, ES512 signatures, ECMR round trips |
| Invalid inputs | Wrong curve, out-of-range coordinates, invalid point, infinity, private field, malformed JSON, duplicate members and oversized payload rejection |
| HTTP | Endpoint/method/error compatibility; body/header bounds, timeouts, concurrency and rate-limit tests |
| Clevis | Official Clevis encrypt/decrypt and LUKS2 binding/unlocking using disposable test volumes on Debian 13 |
| Key storage | Encryption, nonce handling, tamper rejection, interrupted persistence, missing keys, migration exclusions, identity persistence |
| Policy | Disabled/automatic/temporary/biometric behavior; policy races, network changes, permission loss, expiry |
| Android | Merged manifest review, instrumentation, foreground service, reboot, locked screen, Doze, Wi-Fi reconnection |
| Supply chain | Dependency integrity, vulnerability scanning, SBOM, release signing and checksum verification |
| Physical validation | Real Android device and Raspberry Pi 5/Trixie; repeat boot unlock, fallback passphrase and recovery |

Automated jobs must report missing prerequisites as a failure for required release checks, not silently skip them. Use disposable data and no production secrets. The initial debug APK validates the build chain only, not security or protocol readiness.
