# Cryptographic provider qualification

Status: experimental; no production provider is approved. The tang-core module is intentionally not linked into android-app.

- P-521 coordinates are 66 bytes; use Bouncy Castle 1.87 public point/field validation and ASN.1 conversion, not its generic secret-scalar multiplication.
- JCA SHA512withECDSA performs signing, with 132-byte JOSE signatures. Android provider behavior must be validated on real devices.
- Jackson Core 2.23.0 enforces duplicate detection, bounded parsing and an explicit recovery JWK schema. Jackson 3.3 raises minimum Android SDK to 34, incompatible with our provisional API 29 baseline.
- OpenSSL single-point EC_POINT_mul documents a constant-time algorithm for scalars within the group order. The host JNI candidate validates inputs, uses secure BIGNUM allocation, clears native scalar buffers and returns the full point. The caller must clear its scalar array.
- This is not proof of end-to-end constant-time behavior: scalar validation/import, JNI/JVM handling, provider internals, platform ABI, compiler and device effects require separate review. No fallback to a variable-time multiplication.
- CI uses Ubuntu's maintained OpenSSL and JOSE packages solely for host qualification, recording actual versions. This is not the production OpenSSL version. The Android build must use a current supported upstream release with verified provenance, pinned checksum, reviewed licensing, native symbol visibility, ABI-specific builds and device timing tests. Do not package the host binary or link private Android platform libraries.
- OpenSSL 4.1 is the current upstream release series; 3.5 is the supported LTS series. Verify current security patch levels at the point of Android packaging; do not select a vulnerable release.
- Tests compare JWK thumbprints, JWS signatures and ECMR recovery with the official JOSE executable. Debian 13 and current upstream Clevis/Tang full interoperability, multiple signing keys, rotation, native Android packaging and key protection remain pending.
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
