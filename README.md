# TangKey

TangKey is an independent, native Android Tang server for Network-Bound Disk Encryption (NBDE), intended to support LUKS volume unlocking using the official Clevis client on Linux.

**Status:** 1.0.0 RC1 engineering qualification in preparation. No finalized RC or authorized production release is available yet. Do not use for sensitive data.

## Goals

- Native Android application in Kotlin with Jetpack Compose and an English interface.
- Standard Tang interoperability; default TCP port 9090, configurable from 1024 to 65535.
- Android Keystore-backed key protection, trusted network policies, bounded HTTP processing and optional user authorization.
- No root, telemetry, cloud runtime dependency or embedded Linux distribution.
- Free public GitHub infrastructure and standard GitHub Actions runners only.

## Development branches

- [develop](https://github.com/majhaw/TangKey/tree/develop): active work in progress, direct commits and current development documentation; not qualified.
- [main](https://github.com/majhaw/TangKey/tree/main): protected, qualified milestones only. Qualification occurs on frozen milestone PRs, not each development commit.
- Resume development from the latest develop documentation and live checkpoint issue #21 below.

## Documentation

- [Software requirements](docs/SRS.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Threat model](docs/THREAT_MODEL.md)
- [Protocol and reference plan](docs/PROTOCOL.md)
- [Verification plan](docs/TEST_PLAN.md)
- [Development roadmap](docs/ROADMAP.md)
- [Development state and session handoff](docs/DEVELOPMENT_STATE.md)
- [Live checkpoint (issue #21)](https://github.com/majhaw/TangKey/issues/21)
- [Decision log](docs/DECISIONS.md)
- [Qualification evidence](docs/QUALIFICATION.md)
- [RC1 acceptance plan](docs/RC1_ACCEPTANCE.md)
- [Security policy](SECURITY.md)
- [Contribution guidelines](CONTRIBUTING.md)

## License

GNU General Public License v3.0 only (SPDX: GPL-3.0-only). See [LICENSE](LICENSE).
