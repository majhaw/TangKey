// SPDX-License-Identifier: GPL-3.0-only
plugins { id("com.android.application") }

android {
    namespace = "io.github.majhaw.tangkey.vpnfixture"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "io.github.majhaw.tangkey.vpnfixture"
        minSdk = 36
        targetSdk = 37
        versionCode = 1
        versionName = "1-ci-only"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    it.enable = false
}
