plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.majhaw.tangkey"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"
    defaultConfig {
        applicationId = "io.github.majhaw.tangkey"
        minSdk = 29
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 800
        versionName = "0.8.0-alpha"
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    sourceSets["debug"].jniLibs.srcDir(layout.buildDirectory.dir("generated/tangkey-native/jniLibs").get().asFile)
    sourceSets["debug"].assets.srcDir(layout.buildDirectory.dir("generated/tangkey-native/assets").get().asFile)
    sourceSets["debug"].assets.srcDir(project(":transport-netty").layout.buildDirectory.dir("generated/netty-notices/assets").get().asFile)
    packaging {
        resources {
            merges += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/io.netty.versions.properties")
            excludes += "META-INF/INDEX.LIST"
        }
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    debugImplementation(project(":tang-core"))
    debugImplementation(project(":tang-server"))
    debugImplementation(project(":security"))
    debugImplementation(project(":transport-netty"))
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    useJUnitPlatform()
}

// Native sources are built only for the experimental debug variant.
val buildExperimentalNative by tasks.registering(Exec::class) {
    workingDir(rootProject.projectDir)
    commandLine("bash", "tang-core/native/build-android.sh")
    inputs.files(rootProject.file("tang-core/native/build-android.sh"), rootProject.file("tang-core/native/ecmr_jni.c"), rootProject.file("tang-core/native/exports.map"), rootProject.file("tang-core/native/ingress_probe.c"), rootProject.file("tang-core/native/ingress_exports.map"))
    outputs.dir(layout.buildDirectory.dir("generated/tangkey-native"))
    // Do not reuse outputs after a toolchain change; the script verifies the source digest.
    outputs.upToDateWhen { false }
}

tasks.matching { it.name == "preDebugBuild" }.configureEach {
    dependsOn(buildExperimentalNative, ":transport-netty:extractNettyNotices")
}
