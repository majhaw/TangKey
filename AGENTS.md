# TangKey development instructions

- English project content; GPL-3.0-only; independent implementation.
- Default port 9090, configurable 1024–65535.
- Read docs/SRS.md, docs/ARCHITECTURE.md, docs/THREAT_MODEL.md and docs/TEST_PLAN.md before implementation.
- Base protocol decisions on official Tang, Clevis and JOSE and applicable RFCs; no reuse of third-party Android Tang application code or design.
- No custom cryptographic primitives. Treat unverified security properties as unresolved.
- Use free public GitHub standard runners only; no paid runners or Codex requirement.
- Work in branches, add tests, report actual test results and limitations; the maintainer authorizes reviewed PR merges without individual confirmation after successful CI on the exact head and current base. Never bypass protection. Production releases require explicit maintainer approval.
- Never commit private keys or release credentials. Never use debug signing for a production release.
- Build a minimal debug APK before adding cryptographic functionality.

## Dependency and toolchain policy

- Use the latest stable mutually compatible versions, not the latest version of each component in isolation. Verify official release notes, support lifetimes and compatibility matrices before introducing or updating dependencies.
- Reject EOL components and prereleases unless a maintainer explicitly approves a documented exception. Record why any older supported version is necessary.
- Pin versions, action commit SHAs and distribution checksums; use automated update proposals, review transitive dependencies and verify actual CI results before merging. No blind or CI-only unattended merging: review code, risks, current base, exact head and required checks before merging.
- Retain Node.js 24 for official GitHub Actions declaring node24. Do not install an additional Node.js runtime unless the project needs one.


## Continuity and operating rules (mandatory)

- Start each session by reading this file, docs/DEVELOPMENT_STATE.md, docs/ROADMAP.md, docs/DECISIONS.md, docs/QUALIFICATION.md and the [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21). Reconcile these with actual main, open PRs, commit/tree IDs, required checks and logs. Never treat a stale document as proof of CI success.
- Use ordinary ChatGPT conversation when working with the maintainer; do not propose switching to Work. Communicate with the maintainer in French, using tutoiement; repository content remains English. An information question is not action authorization. The standing development authorization covers implementation, testing, corrections and qualified PR merges, not release publication, production signing, paid services or material security requirement changes.
- Every development PR must substantively update docs/DEVELOPMENT_STATE.md, including scope, verified evidence or pending checks, residual risks and next action. Update ROADMAP, DECISIONS and QUALIFICATION when relevant. Keep snapshots truthful; CI results not yet available must be marked pending. Do not manufacture future run IDs.
- At the end of EVERY development cycle, including CI-only or blocked cycles, update the body of issue #21 with the actual latest main SHA, open PR heads and CI run IDs/status, changes/failures/corrections, decisions, remaining risks, next exact action and any genuine maintainer intervention. Keep it open. This live checkpoint is intentionally writable independently of main/CI. Verify the saved body before concluding; if a write fails, explicitly report the failure and retain the checkpoint in an accessible PR branch. Do not commit secrets, screenshots, serials, personal network identifiers or unnecessarily identifying device details.
- Before merging, update/reconcile the branch with current main without force, review the diff, check the exact head and current base and require successful required CI. Recheck live state after merge. Keep small PRs and the existing protected main. If the response must end with CI pending, state that ChatGPT needs a new message to resume; do not claim background execution. No repeated approval request for ordinary qualified PR merges.

## CI efficiency

- Follow docs/CI_OPTIMIZATION.md. Preserve required build-debug, strict base synchronization, full code/security qualification and fail-closed fallback. Prefer one dependent functional PR at a time. No native or test-output caches without separate integrity review. Record actual run durations and mode, distinguish reused proof from a fresh full test run; never report skipped tests as newly executed.

- Maintainer priority (2026-11-29): maximize functional development throughput. Group coherent code and documentation changes before pushing; avoid standalone administrative PRs and repeated manual polling or duplicate log retrieval. Read stable guidance once per session (re-read only when changed); perform a single live state check at resume and one targeted verification before each merge. Use the CI result and exact-tree marker as evidence; inspect detailed logs when failures, anomalies or new qualification evidence require it. Keep the live checkpoint concise and update once per cycle, not after every intermediate action. Preserve mandatory CI, security gates and explicit production release approval.
