# Contributing

Use English for source code, comments, documentation, commit messages and pull requests. All contributions must be compatible with GPL-3.0-only.

Develop independently from third-party Android Tang applications. Use official Tang/Clevis/JOSE implementations, applicable standards, Android documentation and documented requirements as references. Record provenance and review dependency licenses.

Use a dedicated branch and reviewable pull request. Include tests, security impact, known limitations and verification evidence. Never commit secrets. Do not add paid CI services or publish production releases without acceptance review.

Every PR must update the development-state snapshot. Keep the [live checkpoint issue #21](https://github.com/majhaw/TangKey/issues/21) current at the end of every development cycle, even when waiting on CI. Review AGENTS.md for the complete continuity and merge policy. Production release requires explicit approval.
