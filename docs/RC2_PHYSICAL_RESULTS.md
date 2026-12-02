# RC2 1050 maintainer-reported physical campaign

Exact delivered Release-test APK SHA256 66b4c297c46034fe90eaaa1f3c9f7cd2f5d396ba3c23872d9cc7ef51ac9f090d; prior exact automated 501/501 PASS. Maintainer reports 7 PASS, 2 FAIL, no entirely NOT RUN case. Do not infer unreported physical subcases.

| Case | Result | Observation |
|---|---|---|
| RC2-01 | PASS | Update and conservation. |
| RC2-07A | FAIL | Backup child navigation, Settings return anchor, guide links and unwanted Home backup button. |
| RC2-05 | FAIL | Capture restriction only; Recovery interlock reported PASS. Replaced with global biometric opt-in policy for RC3. |
| RC2-08 | PASS | ARM synthetic functional/provider report below. |
| RC2-02 | PASS | Restoration of previously active generation is consistent with archived state; UX capacity, labels and promotion feedback defects. Do not infer unreported Clevis subcases. |
| RC2-03 | PASS | Physical steps 1–8; step 9 NOT RUN physically, covered in automated qualification. Active delete disabled without explanation. |
| RC2-04 | PASS | No additional reported anomaly. |
| RC2-06 | PASS | No additional reported anomaly; unavailable-state variant not separately reported. |
| RC2-07B | PASS | Rename Continue setup to Create new identity; specific isolation/reset method not reported. |

## Raw synthetic provider report

```
Provider self-check: PASS (functional)
Android API: 36
Process architecture: aarch64; 64bit=true
OpenSSL: OpenSSL 4.1.1 1 Dec 2026
JCA probe: keygen=AndroidOpenSSL keyfactory=AndroidOpenSSL sign=AndroidOpenSSL verify=AndroidOpenSSL
P-521 full-point vectors, scalar boundaries, ES512 and JWK: PASS
Timing: complete Kotlin/JNI recovery wrapper; fixed vs random and 256/520-bit synthetic valid scalars; exploratory only.
Round 1 fixed: n=128 p10_ns=2628923 p50_ns=2660923 p90_ns=2689308 p99_ns=2710692
Round 1 random: n=128 p10_ns=2628923 p50_ns=2660385 p90_ns=2692923 p99_ns=2719307
Round 1 256-bit: n=64 p10_ns=2611154 p50_ns=2643692 p90_ns=2661846 p99_ns=4058384
Round 1 520-bit: n=64 p10_ns=2609461 p50_ns=2635693 p90_ns=2668615 p99_ns=4080077
Round 1 paired wide-minus-short: n=64 p10_ns=-42077 p50_ns=-3846 p90_ns=41230 p99_ns=70231
Round 2 fixed: n=128 p10_ns=2621923 p50_ns=2950461 p90_ns=2991384 p99_ns=3024923
Round 2 random: n=128 p10_ns=2615461 p50_ns=2940000 p90_ns=2988846 p99_ns=3016307
Round 2 256-bit: n=64 p10_ns=2946769 p50_ns=2976616 p90_ns=2997308 p99_ns=3005462
Round 2 520-bit: n=64 p10_ns=2941846 p50_ns=2975462 p90_ns=2996539 p99_ns=3013846
Round 2 paired wide-minus-short: n=64 p10_ns=-43154 p50_ns=-3770 p90_ns=41000 p99_ns=62077
Not proof of constant time. No identity data used.

TangKey 1.0.0-rc.2.1050 (version code 1050)
Build number: 1050
Package: io.github.majhaw.tangkey
Variant: Release (non-debuggable)
Native provider: OpenSSL 4.1.1 1 Dec 2026
Build ID: github:46818211622:1
Checkout commit: 2af8d95aeb679b75b4e406d14bf3ee4c2636fa4b
Source tree: edc1fff4dce7656adbed5732157cc7ec7772d393
Source status: tracked-clean
Source: https://github.com/majhaw/TangKey
```

No systematic median increase with wider scalars observed; paired median -3.846/-3.770 us. Exploratory, not equivalence testing, side-channel exclusion or proof of constant time. No native change justified by this report. SR-101 and SR-203 remain open for production; actual Pi boot deferred. RC3_SCOPE.md consolidates all feedback; RC2 not fully accepted.
