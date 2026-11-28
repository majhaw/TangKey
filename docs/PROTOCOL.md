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
