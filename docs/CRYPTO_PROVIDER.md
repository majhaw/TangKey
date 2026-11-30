# Cryptographic provider qualification

Status: experimental; no production provider is approved. The tang-core module and candidate native provider are linked into the Android debug variant only for qualification. The network server and production build remain disabled.

- P-521 coordinates are 66 bytes; use Bouncy Castle 1.87 public point/field validation and ASN.1 conversion, not its generic secret-scalar multiplication.
- JCA SHA512withECDSA performs signing, with 132-byte JOSE signatures. Android provider behavior must be validated on real devices.
- Jackson Core 2.23.0 enforces duplicate detection, bounded parsing and an explicit recovery JWK schema. Jackson 3.3 raises minimum Android SDK to 34, incompatible with our provisional API 29 baseline.
- OpenSSL single-point EC_POINT_mul documents a constant-time algorithm for scalars within the group order. The host JNI candidate validates inputs, uses secure BIGNUM allocation, clears native scalar buffers and returns the full point. The caller must clear its scalar array.
- This is not proof of end-to-end constant-time behavior: scalar validation/import, JNI/JVM handling, provider internals, platform ABI, compiler and device effects require separate review. No fallback to a variable-time multiplication.
- CI uses Ubuntu's maintained OpenSSL and JOSE packages solely for host qualification, recording actual versions. This is not the production OpenSSL version. The Android build must use a current supported upstream release with verified provenance, pinned checksum, reviewed licensing, native symbol visibility, ABI-specific builds and device timing tests. Do not package the host binary or link private Android platform libraries.
- OpenSSL 4.1 is the current upstream release series; 3.5 is the supported LTS series. Verify current security patch levels at the point of Android packaging; do not select a vulnerable release.
- Tests compare JWK thumbprints, JWS signatures and ECMR recovery with the official JOSE executable. Debian 13 and current upstream Clevis/Tang full interoperability, multiple signing keys, rotation, native Android runtime qualification and key protection remain release gates.
- No real key material is used by tests. Only ephemeral test keys may be written to temporary files by the reference CLI tests.

References:
- https://docs.openssl.org/master/man3/EC_POINT_add/
- https://openssl-library.org/source/index.html
- https://www.bouncycastle.org/download/bouncy-castle-java/
- https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.3
- https://github.com/FasterXML/jackson/wiki/Jackson-Release-2.23
- https://developer.android.com/reference/java/security/Signature
- https://www.rfc-editor.org/rfc/rfc7638
- https://www.rfc-editor.org/rfc/rfc7518

## Android debug qualification

OpenSSL 4.1.0 (latest stable upstream on 2026-11-29; non-LTS supported through November 2027) and Android NDK r30 (30.0.16248370) are the candidates. The script pins the release archive SHA-256 and verifies its OpenPGP signature against the published primary signing fingerprint. OpenSSL is statically linked into a single JNI library per ABI (arm64-v8a, armeabi-v7a, x86_64, x86), with API 29 minimum, only the JNI entry points exported, no external crypto shared library dependency, and 16 KiB ELF and APK alignment checks. The upstream Apache-2.0 license and source provenance are included in the debug assets. No Android platform private libcrypto is used.

Run `ANDROID_HOME=/path/to/sdk gradle :android-app:assembleDebug :android-app:assembleDebugAndroidTest` on Linux with the pinned NDK, curl, gpg, perl, GNU make, gawk and a JDK installed. For runtime qualification, use the instrumented test APK and an API 29 x86_64 emulator (or Android device). CI uses a free standard Linux runner and hardware acceleration; a missing prerequisite fails the build. Four smoke tests exercise native version, P-521/ES512, ECMR consistency and invalid scalar rejection. These are not full Clevis interoperability or timing tests, and compiling four ABIs does not establish execution on all four. Physical ARM device validation, platform provider behavior, dependency integrity and source/license review remain mandatory before release.

- https://github.com/openssl/openssl/releases/tag/openssl-4.1.0
- https://github.com/openssl/openssl/blob/openssl-4.1.0/NOTES-ANDROID.md
- https://github.com/android/ndk/releases/tag/r30
- https://developer.android.com/guide/practices/page-sizes
- https://openssl-library.org/source/index.html


## 0.9 candidate source review (2026-11-30; not provider acceptance)
The common product source set now links the same OpenSSL JNI candidate as debug. The reviewed JNI ecmr_jni.c accepts exactly 66-byte scalars and 133-byte uncompressed points, constructs the fixed named P-521 group, checks scalar 0 < d < n, sets BN_FLG_CONSTTIME and verifies a non-infinity on-curve point. EC_POINT_mul uses one variable-point multiplication with no generator term, matching the upstream documented precondition (https://docs.openssl.org/master/man3/EC_POINT_add/). Native cleanup explicitly cleanses scalar/output arrays, clears the scalar and result point, and frees the BN context. Java caller clears its scalar arrays. This does not establish timing independence of BN_bin2bn/BN_cmp, allocation, identity validation, JNI/JVM or repeated repository/HTTP operations; BN_secure_new/BN_CTX_secure_new are allocation requests, not evidence that secure heap is initialized or that the process cannot page/copy memory. No claim of protected hardware scalar execution, full zeroization, constant-time whole-path, or FIPS validation. JCA supplies key generation/signing/verification; BC is used for public coordinate checks and DER conversion. Jackson has bounded streaming parsing and explicit schema. No custom cryptographic primitives or Java scalar-multiply fallback.

Added Android group-order boundary regression: valid n-1 gives the negative public point, n/n+1/all-ones rejected rather than reduced; uses generated disposable public point and JCA group parameters. This is correctness, not side-channel evidence. Expected Android suite now 146 tests on the next snapshot; not yet executed. Preserve physical ARM provider check and a separate device timing investigation with synthetic scalar classes, warm-up, randomized interleaving, measured sample distribution and environmental controls; statistical non-detection is not proof. Review repeated private import/range-check and JCA provider selection against actual patched binaries before production; unresolved end-to-end side-channel concerns remain a release gate. Official OpenSSL 4.1.1 not yet in downloads; pin and requalify after publication.


### Maintainer decision — continue 0.9 qualification with OpenSSL 4.1.0 (2026-11-30)

The maintainer explicitly instructs continued development and qualification using the existing official pinned OpenSSL 4.1.0, followed by migration to 4.1.1 when officially available. This supersedes the previous scheduling decision to hold the next automated qualification until the upstream patch. Preserve current archive verification, build pins, security tests, reviewed scope, fail-closed controls and all residual-risk findings. No assertion that 4.1.0 is vulnerability-free or that preliminary interface review is a complete reachability proof. This decision authorizes continued testing, not production signing/publication or a blanket waiver of security acceptance criteria. Requalify the current develop tree with the pending graphics AAR attribution and FR-104 command-template regressions using the existing milestone PR #33; record exact head/base/tree and actual results. Evaluate any controlled physical candidate and remaining security gates against the actual qualified evidence before distribution. Migrate to the official 4.1.1 archive after publication and verification of its integrity and compatibility, and repeat applicable full qualification; do not inherit the 4.1.0 evidence as proof of patched binaries. No version or runtime change in this documentation increment.
