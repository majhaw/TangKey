plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
dependencies {
    api(project(":tang-server"))
    implementation(project(":tang-core"))
    implementation("io.netty:netty-transport:4.2.21.Final")
    implementation("io.netty:netty-codec-http:4.2.21.Final")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.test { useJUnitPlatform() }

// Preserve original upstream license/notice resources per resolved Netty artifact.
val runtime = configurations.named("runtimeClasspath")
val noticeAssets = layout.buildDirectory.dir("generated/netty-notices/assets")
tasks.register("extractNettyNotices") {
    inputs.files(runtime)
    inputs.dir("licenses/upstream")
    outputs.dir(noticeAssets)
    doLast {
        val root = noticeAssets.get().asFile
        root.deleteRecursively()
        val upstream = file("licenses/upstream")
        check(upstream.resolve("LICENSE.txt").isFile && upstream.resolve("NOTICE.txt").isFile) { "Missing versioned upstream Netty notices" }
        copy { from(upstream); into(root.resolve("licenses/netty/upstream")) }
        val artifacts = runtime.get().resolvedConfiguration.resolvedArtifacts
            .filter { it.moduleVersion.id.group == "io.netty" }
            .sortedBy { it.name }
        check(artifacts.isNotEmpty()) { "No resolved Netty artifacts" }
        for (artifact in artifacts) {
            check(artifact.moduleVersion.id.version == "4.2.21.Final") { "Unexpected Netty version" }
            val dest = root.resolve("licenses/netty/" + artifact.name)
            copy {
                from(zipTree(artifact.file))
                include("LICENSE*", "NOTICE*", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/license/**", "META-INF/licenses/**")
                into(dest)
            }
            val inventory = root.resolve("licenses/netty/" + artifact.name + "/ARTIFACT.txt")
            inventory.parentFile.mkdirs()
            inventory.writeText(artifact.moduleVersion.id.toString() + "\nSee upstream/LICENSE.txt and upstream/NOTICE.txt.\n")
            println("Preserved Netty notices: " + artifact.name + ":" + artifact.moduleVersion.id.version)
        }
    }
}
