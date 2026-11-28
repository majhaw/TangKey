# TangKey development instructions

- English project content; GPL-3.0-only; independent implementation.
- Default port 9090, configurable 1024–65535.
- Read docs/SRS.md, docs/ARCHITECTURE.md, docs/THREAT_MODEL.md and docs/TEST_PLAN.md before implementation.
- Base protocol decisions on official Tang, Clevis and JOSE and applicable RFCs; no reuse of third-party Android Tang application code or design.
- No custom cryptographic primitives. Treat unverified security properties as unresolved.
- Use free public GitHub standard runners only; no paid runners or Codex requirement.
- Work in branches, add tests, report actual test results and limitations; do not merge or publish releases without maintainer approval.
- Never commit private keys or release credentials. Never use debug signing for a production release.
- Build a minimal debug APK before adding cryptographic functionality.

## Dependency and toolchain policy

- Use the latest stable mutually compatible versions, not the latest version of each component in isolation. Verify official release notes, support lifetimes and compatibility matrices before introducing or updating dependencies.
- Reject EOL components and prereleases unless a maintainer explicitly approves a documented exception. Record why any older supported version is necessary.
- Pin versions, action commit SHAs and distribution checksums; use automated update proposals, review transitive dependencies and verify actual CI results before merging. No unattended merging.
- Retain Node.js 24 for official GitHub Actions declaring node24. Do not install an additional Node.js runtime unless the project needs one.
