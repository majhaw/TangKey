import groovy.json.JsonOutput
import java.security.MessageDigest
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// One version policy for both variants, manifest verification and test signing.
val buildVersion = providers.exec {
    workingDir(rootProject.projectDir)
    commandLine("python3", rootProject.file(".github/scripts/build_version.py").absolutePath)
}.standardOutput.asText.get().trim().split(":")
check(buildVersion.size == 2) { "Invalid build version output" }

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
        versionCode = buildVersion[0].toInt()
        versionName = buildVersion[1]
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    sourceSets["debug"].jniLibs.srcDir(layout.buildDirectory.dir("generated/tangkey-native/jniLibs").get().asFile)
    sourceSets["release"].jniLibs.srcDir(layout.buildDirectory.dir("generated/tangkey-native/productJniLibs").get().asFile)
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/tangkey-native/assets").get().asFile)
    sourceSets["main"].assets.srcDir(project(":transport-netty").layout.buildDirectory.dir("generated/netty-notices/assets").get().asFile)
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
    implementation(project(":tang-core"))
    implementation(project(":tang-server"))
    implementation(project(":security"))
    implementation(project(":transport-netty"))
    debugImplementation(project(":transport-qualification"))
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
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

// A single native build produces diagnostic/debug and product-only ABI directories.
val buildTangNative by tasks.registering(Exec::class) {
    workingDir(rootProject.projectDir)
    commandLine("bash", "tang-core/native/build-android.sh")
    inputs.files(rootProject.file(".github/scripts/build_provenance.py"), rootProject.file(".github/scripts/native_build_evidence.py"), rootProject.file("tang-core/native/build-android.sh"), rootProject.file("tang-core/native/ecmr_jni.c"), rootProject.file("tang-core/native/exports.map"), rootProject.file("tang-core/native/ingress_probe.c"), rootProject.file("tang-core/native/vpn_peers.h"), rootProject.file("tang-core/native/wipe_bytes.h"), rootProject.file("tang-core/native/ingress_exports.map"), rootProject.file("tang-core/native/ingress_product_exports.map"))
    outputs.dir(layout.buildDirectory.dir("generated/tangkey-native"))
    // Do not reuse outputs after a toolchain change; the script verifies the source digest.
    outputs.upToDateWhen { false }
}

tasks.matching { it.name == "preDebugBuild" || it.name == "preReleaseBuild" }.configureEach {
    dependsOn(buildTangNative, ":transport-netty:extractNettyNotices")
}


// Preliminary release runtime inventory. Resolve actual artifacts, not just
// declared dependencies. No repository URL, credential, local path or key in
// the output. The production source-set promotion is a separate review gate.
androidComponents.onVariants(androidComponents.selector().withName("release")) { variant ->
    val releaseRuntime = variant.runtimeConfiguration
    val releaseInventory = layout.buildDirectory.file("reports/tangkey/release-runtime-inventory.json")
    tasks.register("collectReleaseRuntimeInventory") {
    inputs.files(releaseRuntime)
    outputs.file(releaseInventory)
    outputs.upToDateWhen { false }
    doLast {
        fun sha256(file: java.io.File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { stream ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        fun identity(component: ComponentIdentifier): Map<String, String> = when (component) {
            is ModuleComponentIdentifier -> mapOf("kind" to "maven",
                "group" to component.group, "name" to component.module, "version" to component.version,
                "ref" to "maven:${component.group}:${component.module}:${component.version}")
            is ProjectComponentIdentifier -> mapOf("kind" to "project", "name" to component.projectPath,
                "ref" to "project:${component.projectPath}")
            else -> error("Unreviewed release dependency component type")
        }
        val incoming = releaseRuntime.incoming
        val graph = incoming.resolutionResult
        val root = identity(graph.rootComponent.get().id).getValue("ref")
        val components = graph.allComponents.map { component ->
            val children = component.dependencies.map { dependency ->
                check(dependency is ResolvedDependencyResult) { "Unresolved release graph dependency" }
                identity(dependency.selected.id).getValue("ref")
            }.distinct().sorted()
            identity(component.id) + mapOf("dependsOn" to children)
        }.sortedBy { it["ref"].toString() }
        check(components.map { it["ref"] }.distinct().size == components.size) { "Duplicate graph component" }
        val resolved = incoming.artifacts.artifacts
        check(resolved.isNotEmpty()) { "No resolved release artifacts" }
        val occurrences = resolved.map { artifact ->
            val identity = identity(artifact.id.componentIdentifier)
            val file = artifact.file
            check(file.isFile && file.length() > 0) { "Missing resolved artifact file" }
            identity + mapOf("file" to file.name, "sha256" to sha256(file))
        }.sortedWith(compareBy({ it["kind"] }, { it["group"] ?: "" },
            { it["name"] }, { it["version"] ?: "" }, { it["file"] }, { it["sha256"] }))
        // AGP/Gradle may expose the same resolved file through more than one
        // variant. Collapse only byte-identical component/file observations,
        // record their multiplicity, and refuse conflicting content.
        val grouped = occurrences.groupBy { it.getValue("ref") to it.getValue("file") }
        val duplicates = mutableListOf<Map<String, Any>>()
        val entries = grouped.map { (key, copies) ->
            check(copies.distinct().size == 1) {
                "Conflicting release artifact bytes: ${key.first} / ${key.second}"
            }
            if (copies.size > 1) duplicates += mapOf(
                "ref" to key.first, "file" to key.second,
                "sha256" to copies.first().getValue("sha256"), "occurrences" to copies.size)
            copies.first()
        }
        check(entries.isNotEmpty() && entries.distinct().size == entries.size)
        val data = mapOf("format" to "tangkey-runtime-inventory-v2",
            "scope" to "resolved release runtime classpath graph and artifacts",
            "root" to root, "components" to components, "artifacts" to entries,
            "resolvedArtifactOccurrences" to occurrences.size,
            "identicalArtifactDuplicates" to duplicates,
            "nativeSourceCandidate" to mapOf(
                "name" to "OpenSSL", "version" to "4.1.1", "license" to "Apache-2.0",
                "source" to "https://github.com/openssl/openssl/releases/download/openssl-4.1.1/openssl-4.1.1.tar.gz",
                "sourceSha256" to "cb6a1080edd2f71fd0cf785d57df479fe67998aa166151f407cb50e50db8fc62",
                "note" to "Pinned source candidate; verify actual compiled and packaged native code separately"))
        val output = releaseInventory.get().asFile
        output.parentFile.mkdirs()
        output.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(data)) + "\n", Charsets.UTF_8)
        println("Release runtime artifacts inventoried: " + entries.size +
            " from " + occurrences.size + " resolved observations; duplicate groups: " + duplicates.size)
    }
}

}
