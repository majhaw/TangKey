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
    implementation(project(":transport-netty"))
    implementation("io.netty:netty-transport:4.2.21.Final")
    implementation("io.netty:netty-codec-http:4.2.21.Final")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.test { useJUnitPlatform() }
