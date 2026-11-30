pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "TangKey"
include(":android-app")
include(":tang-core")
include(":tang-server")
include(":interop-tests")
include(":security")
include(":transport-netty")

include(":transport-qualification")

// Separate emulator-only VPN fixture, never a dependency of TangKey.
include(":vpn-fixture")
