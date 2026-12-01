# RC2 differential physical acceptance — draft

No physical intervention before delivery of the single complete, independently verified Release-test RC2 after all M01–M22 engineering work and exact-tree CI. RC1 1044 is the installed baseline; prior reported 5/5 applicable checks remain attached to RC1. Do not replay unchanged topology, networking, Pi live service or cleanup tests without a specific change-impact reason. Actual Pi boot remains DEFERRED / NOT RUN, not waived. No real disks, real identity deletion, uninstall, boot or production migration.

| Case | Delta and expected behavior |
| --- | --- |
| RC2-01 | Update in place from 1044 with same test certificate; verify version/provenance, all generations and settings unchanged. |
| RC2-02 | Only with disposable identity and independently verified fallback, rotate, choose original active generation, confirm unchanged fingerprints and both old/new pinned Clevis behaviors; verify refreshed active command after explicit restart. |
| RC2-03 | With expendable generations only, delete retained then active with explicit successor; check removed generation denial, preserved generation recovery, cancellation and no settings change. |
| RC2-04 | Authenticate backup once, inspect current/archive generations, cancel without mutation, replace expendable readable target with confirmation; verify exact all-generation restoration. Check picker cancellation/return and invalid credential diagnostics. |
| RC2-05 | While Recovery holds lease, check disabled mutations, available read-only export/verify, explicit Stop and automatic re-enable; no implicit restart. Protected screens and terminology. |
| RC2-06 | On isolated expendable identity, explicit full deletion, no silent generation, settings retained; unavailable-state deletion only if safe to establish without jeopardizing data. Otherwise NOT RUN. |

Before delivery, finalize these cases against actual diff and CI evidence, including any newly changed provider diagnostics or specific residual risks. Do not manufacture physical evidence from automated tests. No user action requested now. Production requires separate SR-101/SR-203 disposition, boot gate disposition and explicit authorization.
