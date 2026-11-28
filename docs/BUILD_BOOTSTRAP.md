# Android build bootstrap

This milestone validates the Android build chain only. The app displays a development warning and the default port (9090). It has no network permission, server or cryptographic functionality. Do not use it to protect data.

Toolchain: JDK 17, Gradle 8.13, Android Gradle Plugin 8.13.2, Kotlin/Compose compiler 2.3.0, compile/target API 36, provisional minimum API 29. Versions are deliberately fixed for this bootstrap and must be reviewed before release.

The CI job uses a standard public ubuntu-24.04 runner, verifies the Gradle distribution SHA-256, runs unit tests and Android lint, compiles and checks the debug APK, and uploads it for three days. It does not publish a release or access signing secrets. The debug application ID ends in .debug.

The initial bootstrap downloads a verified Gradle distribution rather than committing an unverified wrapper JAR. A verified Gradle wrapper, dependency verification and additional supply-chain controls are required before production.

See the Actions tab for actual build status. No successful build is claimed until the CI result is available.
