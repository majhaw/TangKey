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
