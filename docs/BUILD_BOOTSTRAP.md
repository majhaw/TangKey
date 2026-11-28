# Android build bootstrap

This milestone validates the Android build chain only. The app displays a development warning and the default port (9090). It has no network permission, server or cryptographic functionality. Do not use it to protect data.

## Toolchain baseline (2026-11-29)

- Temurin JDK 25 LTS for builds; Android Java/Kotlin bytecode target 17 (not a runtime JDK dependency).
- Gradle 9.7.0, Android Gradle Plugin 9.3.1 with built-in Kotlin, Kotlin/Compose compiler 2.4.21.
- Android compile API 37.1, target API 37, Build Tools 37.0.0, provisional minimum API 29.
- Compose BOM 2026.11.01, Activity Compose 1.13.0, JUnit Jupiter 6.1.3.
- Checkout 7.0.1, Setup Java 6.3.0, Upload Artifact 7.0.2, all pinned to commit SHAs and declaring the official Node.js 24 action runtime. No separate Node.js installation.

## Compatibility decisions

Use the latest stable mutually compatible versions, not independently latest versions. Avoid EOL components and prereleases. Kotlin 2.4.21 officially lists Gradle 9.7.0 and AGP 9.3.1 as upper fully supported bounds; Gradle 9.9.3 and AGP 9.5.3 are therefore deferred pending an updated compatibility matrix or a reviewed exception. The SDK catalog uses dotted identifiers: platforms;android-37.0, platforms;android-37.1 and platforms;android-37.2. The earlier attempt failed because the undotted package did not exist. API 36 was tried for diagnosis; AAR metadata requires API 37.1 for Compose 1.13.0 (run 46201046055). Compile API 37.1 is the highest documented minor API compatible with AGP 9.3.1; API 37.2 requires AGP 9.4.0 or higher. Keep target API 37 and min API 29. See https://developer.android.com/studio/releases for the compatibility matrix. Java 17 bytecode target preserves the existing Android baseline and is distinct from build JDK 25. Node.js 24 is retained as the runtime declared by upstream actions. Dependabot proposals must pass CI and compatibility/security review; never automatically merge upgrades.

References:
- https://kotlinlang.org/docs/gradle-configure-project.html
- https://developer.android.com/build/releases/agp-9-3-0-release-notes
- https://developer.android.com/build/migrate-to-built-in-kotlin
- https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler
- https://developer.android.com/jetpack/androidx/releases/activity
- https://docs.junit.org/6.1.3/running-tests/build-support.html
- https://android.googlesource.com/platform/frameworks/support/+/bba9d6bf9a2d852ecb9a5eb0a34bb0acdfdfd458/gradle/wrapper/gradle-wrapper.properties (Gradle 9.7.0 binary SHA-256)

The CI job uses a free public ubuntu-24.04 standard runner, verifies the pinned Gradle distribution checksum, runs unit tests and lint, checks that tests executed, compiles and checks the debug APK, and uploads it for three days. It does not publish a release or access signing secrets. Debug application ID ends in .debug.

The initial bootstrap downloads a verified Gradle distribution rather than committing an unverified wrapper JAR. A verified Gradle wrapper, dependency verification and additional supply-chain controls remain required before production.

See Actions for actual build status. No successful build of this baseline is claimed until the CI result is available.
