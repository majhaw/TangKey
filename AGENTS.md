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
