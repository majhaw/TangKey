# OpenSSL 4.1.1 provider risk disposition — working review

2026-12-01. Frozen #44 head 440af9f896bcc01296ff3edc42ac6a7cc643d195, tree a0a412c36563b0502035763e2b77436743b329b0; actual new binaries pending. Not production clearance.

Official upstream release: https://api.github.com/repos/openssl/openssl/releases/tags/openssl-4.1.1 ; https://openssl-library.org/news/vulnerabilities-4.1/ . The 16 fixes (maximum Moderate) are scoped below against the direct calls of the existing JNI recovery interface. Bundled OpenSSL is statically linked; only the crypto JNI entrypoints are exported in the qualified 1037 ELF. This is not exhaustive transitive reachability proof.

| CVE-2026 | Fixed area | Direct application path |
|---|---|---|
| 120665 | ECH name verification | No bundled TLS/ECH |
| 120667 | Cached ASN.1 length overflow | No untrusted ASN.1 passed to native ECMR; bounded JWK |
| 123780 | ECH transcript growth | No bundled TLS/ECH |
| 35190 | TLS1.3 key share | No bundled TLS |
| 84785 | QUIC fragment reassembly | No QUIC |
| 84786 | DANE null dereference | No bundled DANE |
| 88822 | QUIC peer detection | No QUIC |
| 88823 | AES-GCM-SIV AAD | Storage JCA AES-GCM is distinct |
| 95691 | QUIC retransmission | No QUIC |
| 95692 | AES-GCM-SIV IV | No bundled GCM-SIV |
| 107493 | PEM X509 reader | No PEM/X509 parser exposed by JNI |
| 107494 | QUIC connection ID queue | No QUIC |
| 107496 | CMS encrypt order 1 | No CMS, fixed named P-521 group |
| 120666 | AES-SIV AAD | No bundled SIV |
| 121482 | CRL distribution points | No certificate/CRL processing exposed by JNI |
| 124709 | QUIC rejected streams | No QUIC |

Do not infer that every fixed function is absent from the ELF or that Android/JCA providers are unaffected. Migration remains appropriate. Official archive digest pinned, detached signature must pass actual CI; local download DNS failed.

## Open findings

- BN import and range comparison: exact same bn_lib.c across versions; value-dependent operations remain. Fixed 66-byte input, strict range, BN_FLG_CONSTTIME and named-group single-point multiplication are retained. OPEN; no remote exploit demonstrated and no proof of absence. Do not remove validity checks, implement custom scalar arithmetic or claim whole-path constant time.
- Generic EC method: prior four ABI macros and source evidence support expected path; #44 pins reviewed configuration explicitly. Exact new build evidence and runtime functional check required. Macros alone are not runtime dispatch proof.
- Memory lifetime: native scalar/result cleansing, authenticated payload and temporary scalar clearing, plus #44 owned raw JNI result and conversion slices cleanup. New regression pending full CI. JWK strings, BigInteger, JCA objects and JVM/provider copies cannot be guaranteed erased. Secure allocation requests are not secure heap initialization proof. No FIPS or hardware-backed ECMR claim.
- 1037 ARM JCA provider report and timing medians (+0.112%/-0.125%, 128 samples per group each round) are functional/exploratory. No significance inference from aggregate quantiles. Changed provider needs targeted functional ARM and disposable client delta after exact signed artifact verification. No real secret data.
- Existing explicit network/session authorization, bounded workload and Stop reduce exposure, not a proof against authorized-client timing observation. Preserve trust boundary and fail-closed behavior.

SR-101 and SR-203 disposition remains OPEN. SRS requires provider/side-channel review, minimized plaintext lifetime with acknowledged JVM limits and no unresolved high/critical findings. Assess residual severity and controls with rationale before production, not an automatic downgrade based on passing tests. Actual case17b boot explicitly deferred, NOT RUN; completed 1037 live Pi and Android physical evidence retained. No reboot or repeat unrelated campaign now. No production authorization.
