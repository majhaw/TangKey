# RC2 grouped development scope — 2026-12-02

Maintainer authorizes all M01–M22 in one consolidated RC2; no physical verification before complete RC2. Follow AGENTS.md latest directives: develop without routine compilation, one frozen milestone PR after all independently actionable engineering work, exact-tree required full CI, squash merge and non-compiling exact-tree reuse, isolated nonproduction signature verification, one Release-test APK and differential physical campaign. Preserve RC1 and historical evidence, no production signing/publication.

| ID | Deliverable / verification | Status |
| --- | --- | --- |
| M01 | Authenticated backup import over readable identity; explicit warning and confirmation, exact target and archive binding | Repository and protected UI implemented; tests pending execution |
| M02 | Delete entire local identity, preserve settings | Repository and protected UI implemented; tests pending execution |
| M03 | Delete any generation; explicitly choose successor for active deletion; last uses whole deletion | Core/repository/protected UI implemented; tests pending execution |
| M04 | Select active existing generation, no generated keys | Core/repository/protected UI implemented; tests pending execution |
| M05 | Mutations disabled while Recovery owns lease, explicit Stop action and automatic refresh; read-only actions available | Lease-aware menu and protected screen controls implemented; regression pending |
| M06 | Targeted retained-pin advertisement exposes only requested retained verification key and active exchange key; no trust bypass | Core and retained-pin Clevis fixture updated; qualification pending |
| M07 | Remove redundant credential prompts; no mandatory backup prerequisite for newly authorized mutations | Product mutations require explicit confirmation; one-time import credential session; export readback retained |
| M08 | Preserve public selections/confirmation across picker only while valid; no persistent credentials or stale grants | Single credential picker before public import confirmation; no saved secret; lifecycle regression pending |
| M09 | Distinct sanitized diagnostics for archive authentication/shape, service busy, capacity, storage and stale confirmation | Typed import and mutation diagnostics implemented; read-only verification and broader review pending |
| M10 | Refresh identities and Clevis commands after every mutation | Pending |
| M11 | Explicit deletion of unavailable identity, never silent repair | Repository and protected UI implemented; tests pending |
| M12 | Review four-generation bound, archive and response sizes and performance; keep bound unless justified safe change | Pending review |
| M13 | Remove experimental product terminology without exposing debug diagnostics | Product identity menus and Recovery notification updated; full terminology review pending |
| M14 | SR-101 source and evidence disposition, no unsupported constant-time claim | Open |
| M15 | SR-203 owned-buffer and provider memory lifetime disposition, no unsupported erasure claim | Open |
| M16 | Test interruption, storage errors, stale snapshot, service race and deletion fail-closed behavior | Initial repository design; fault coverage pending |
| M17 | Both-engine real Clevis multigeneration regressions after promotion/deletion, old/new pins, no trust bypass | Initial retained-pin fixture; remaining scenarios pending |
| M18 | Review pinned dependency compatibility and PR #3; fresh supply-chain gate | Pending review |
| M19 | Align SRS, architecture, key lifecycle, threat model, user guide and requirements traceability | Pending |
| M20 | Consolidate historical physical evidence by exact candidate; RC1 5/5 maintainer-reported only | RC1 report added; final consolidation pending |
| M21 | Prepare impact-based single RC2 physical campaign, no routine replay | Pending |
| M22 | Define safe migration between incompatible Release-test/production certificates, verified backup/fallback; production approval separate | Pending |

No new build, APK or physical request at this source increment. Existing format and generation limit preserved; existing backup-required legacy rotation/retirement entrypoints are unchanged pending UI/action review. Unknown files are preserved. An interrupted explicit full deletion may leave the namespace unavailable until explicit retry; there is no automatic regeneration, no claim of cross-Keystore/filesystem atomicity or absolute erasure. Do not equate source changes with qualified behavior.
