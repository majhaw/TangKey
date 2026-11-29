# Protocol reference plan

TangKey is an independent implementation. Technical decisions shall be derived from official protocol implementations, standards, Android documentation and project requirements. No third-party Android Tang application source or design is used as a reference.

## Authoritative references

- Tang: https://github.com/latchset/tang
- Clevis: https://github.com/latchset/clevis
- JOSE: https://github.com/latchset/jose
- RFC 7515 (JWS): https://www.rfc-editor.org/rfc/rfc7515
- RFC 7517 (JWK): https://www.rfc-editor.org/rfc/rfc7517
- RFC 7518 (JWA): https://www.rfc-editor.org/rfc/rfc7518
- RFC 7638 (JWK thumbprints): https://www.rfc-editor.org/rfc/rfc7638
- Android Keystore: https://developer.android.com/privacy-and-security/keystore
- Android foreground services: https://developer.android.com/develop/background-work/services/fgs
- OWASP MASVS: https://mas.owasp.org/MASVS/

ECMR is not standard ECDH: interoperability must be established against the reference JOSE implementation, including full-point representation and recovery semantics. Do not infer wire behavior from generic ECDH APIs.

## Work before implementation

Record exact reference versions and source locations, endpoint behavior, JOSE serialization, key selection, curve constraints, errors and test vectors. Validate signing thumbprints and enrollment with official Clevis. Record protocol decisions in this document as evidence is obtained. Default TCP port 9090 is a project requirement; alternate ports are configurable.

## Versioned reference baseline (2026-11-29)

Use both the current upstream versions and the Debian Trixie distribution versions for interoperability testing. Record exact installed Debian package versions in CI, since security updates may change them.

| Reference | Upstream stable release and commit | Debian 13 package baseline |
|---|---|---|
| Tang | [v16](https://github.com/latchset/tang/tree/be1495a676a9908e4179a4517b36b9381be3a245) | [15-2](https://packages.debian.org/source/trixie/tang) |
| Clevis | [v25](https://github.com/latchset/clevis/tree/dcabb67e3d8ce3d09980005af541d844b32bd84b) | [20-1](https://packages.debian.org/source/trixie/clevis) |
| JOSE | [v15](https://github.com/latchset/jose/tree/6ef9a79821a4252efd12490d34607e3db9d0615a) | [14-2](https://packages.debian.org/source/trixie/jose) |

Relevant reference locations:
- [Tang HTTP handlers](https://github.com/latchset/tang/blob/be1495a676a9908e4179a4517b36b9381be3a245/src/tangd.c#L75-L194): signed advertisements, recovery input validation, key selection, error mapping and public JWK response.
- [JOSE ECMR implementation](https://github.com/latchset/jose/blob/6ef9a79821a4252efd12490d34607e3db9d0615a/lib/openssl/ecmr.c#L75-L120): full-point elliptic curve exchange, not x-coordinate-only ECDH.
- [Clevis enrollment](https://github.com/latchset/clevis/blob/dcabb67e3d8ce3d09980005af541d844b32bd84b/src/pins/tang/clevis-encrypt-tang): trust in signing thumbprint and JWE binding.
- [Clevis recovery](https://github.com/latchset/clevis/blob/dcabb67e3d8ce3d09980005af541d844b32bd84b/src/pins/tang/clevis-decrypt-tang): blinding and recovery, support for embedded advertisement and optional tang_pub field/fallback. Test both distribution and upstream client behavior before deciding which optional response extensions are required.

The reviewed reference recovery handler returns ECMR public key material with algorithm and key operations metadata. The current upstream Clevis client additionally handles optional tang_pub and advertisement retrieval fallback. Do not assume new-client behavior is identical to Debian 13; verify both, including old bindings, rotated keys and trust pinning.

## Cryptographic provider evaluation (open)

The provider must expose full P-521 point multiplication with strict scalar/point validation and documented secret-scalar timing protections. Standard Android ECDH interfaces returning only an x-coordinate are not sufficient for ECMR. OpenSSL is a candidate: [supported releases](https://openssl-library.org/source/index.html) and [EC_POINT_mul semantics](https://docs.openssl.org/3.5/man3/EC_POINT_add/). Compare the current stable release and supported LTS series with other maintained providers; assess Android integration, native ABI packaging, license compatibility, version pinning, side channels and testing. No provider is approved or implemented yet.

## HTTP milestone: strict route contract and host fixture

The transport-neutral tang-server module accepts GET /adv (also /adv/), GET /adv/{signing-thumbprint}, and POST /rec/{exchange-thumbprint}. The initial SHA-256-only profile uses 43-character base64url thumbprints and rejects ambiguous encoded paths, query strings, oversized JWKs and unsupported media types. Successful responses use application/jose+json and application/jwk+json. Error responses are empty; no exception or key material is returned. Unknown key: 404; wrong method: 405; invalid JWK: 400; unauthorized recovery: 403; oversized body: 413; unsupported media: 415; budget exhausted: 429; unavailable key backend: 503. Some stricter errors differ from upstream and require compatibility review. No SHA-1 legacy key lookup is implemented. Recovery is denied by default, uses actual socket peer, a global eight-attempt-per-second fixed-window budget and at most two concurrent private operations. Policy is checked before and after cryptography, immediately before synchronous emission; network emission and revocation cannot be made atomic by this interface alone.

The interop-tests module uses the JDK HttpServer as a disposable **loopback-only** fixture; it is not shipped on Android. It creates ephemeral keys, binds 127.0.0.1:9090, bounds its executor and request body, and rejects transfer encoding and duplicate length/type headers. CI resolves an official Debian 13 image digest, records package versions and tests pinned Clevis enrollment, decrypt, invalid JWK and wrong thumbprint. It intentionally does not access real LUKS devices. The Android transport engine remains unselected: Ktor 3.6.2 (Apache-2.0) is a candidate, but minimum API 29, connection/header/body limits, deadlines and native runtime behavior must be verified before enabling network permissions. See https://ktor.io/docs/releases.html and https://ktor.io/docs/faq.html. No server is connected to android-app in this milestone. Keystore, actual network authorization, key rotation, full LUKS integration and physical tests remain release gates.

## LUKS2 file-based qualification

The Debian 13 interop client additionally installs `clevis-luks` and `cryptsetup-bin`. Its dedicated unprivileged container creates a fresh regular file, generates a random test-only fallback passphrase, formats a LUKS2 header, binds keyslot 1 using the pinned signing thumbprint, and retrieves the Clevis key with `clevis luks pass`. `cryptsetup open --test-passphrase` checks the recovered key against keyslot 1 and the original passphrase against keyslot 0. The host then stops the actual TangKey fixture; the same container must reject offline Clevis recovery and still accept the fallback passphrase. No block device, loop device, mount, device-mapper activation, host volume or privileged container is used. All secrets and files are disposable and never printed. PBKDF2 with 1000 iterations is explicitly a test-only speed setting, not a recommended production setting. This test validates keyslot recovery, not filesystem activation or boot unlocking.

References: https://github.com/latchset/clevis/blob/v20/src/luks/tests/pass-tang-luks2 and https://manpages.debian.org/trixie/cryptsetup-bin/cryptsetup-open.8.en.html .
