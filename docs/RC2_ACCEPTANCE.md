# RC2 differential physical acceptance — draft

No physical intervention before delivery of the single complete, independently verified Release-test RC2 after all M01–M25 and M27 engineering work (M26 rejected) and exact-tree CI. RC1 1044 is the installed baseline; prior reported 5/5 applicable checks remain attached to RC1. Do not replay unchanged topology, networking, Pi live service or cleanup tests without a specific change-impact reason. Actual Pi boot remains DEFERRED / NOT RUN, not waived. No real disks, real identity deletion, uninstall, boot or production migration.

| Case | Delta and expected behavior |
| --- | --- |
| RC2-01 | Update in place from 1044 with same test certificate; verify version/provenance, all generations and settings unchanged. |
| RC2-02 | Only with disposable identity and independently verified fallback, rotate, choose original active generation, confirm unchanged fingerprints and both old/new pinned Clevis behaviors; verify refreshed active command after explicit restart. |
| RC2-03 | With expendable generations only, delete retained then active with explicit successor; check removed generation denial, preserved generation recovery, cancellation and no settings change. |
| RC2-04 | Authenticate backup once, inspect current/archive generations, cancel without mutation, replace expendable readable target with confirmation; verify exact all-generation restoration. Check picker cancellation/return and invalid credential diagnostics. |
| RC2-05 | While Recovery holds lease, check disabled mutations, available read-only export/verify, explicit Stop and automatic re-enable; no implicit restart. Protected screens and terminology. |
| RC2-06 | On isolated expendable identity, explicit full deletion, no silent generation even after reopening/relaunch, settings retained; unavailable-state deletion only if safe to establish without jeopardizing data. Otherwise NOT RUN. |
| RC2-07 | Verify Home/Settings/Activity navigation, distinct Backup & restore, advanced key management, no persistent backup status indicator. On a genuinely isolated fresh installation only, verify first-use choice (import before generation or Continue setup without key-specific confirmation), unique identity and no implicit Recovery grant. Do not erase an existing installation to test; reuse automated isolated first-use evidence if sufficient. |

| RC2-08 | Changed offline provider diagnostic only: same representative Release-test build, Recovery stopped, synthetic data only. Review functional result and paired 256/520-bit quantiles from both rounds plus existing fixed/random series. Preserve raw report/provenance. Functional PASS is distinct from timing evidence; material unexplained anomaly is a blocker for production, not a reason to weaken checks. No real identity or Pi reboot. |

Before delivery, finalize these cases against actual diff and CI evidence; omit redundant physical subcases adequately covered by unchanged historical evidence or automated isolated fixtures and document the reason. Do not manufacture physical evidence from automated tests. No user action requested now. Production requires separate SR-101/SR-203 disposition, boot gate disposition and explicit authorization.
