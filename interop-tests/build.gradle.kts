plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
dependencies {
    implementation(project(":tang-core"))
    implementation(project(":tang-server"))
    implementation(project(":transport-qualification"))
}
application {
    mainClass.set("io.github.majhaw.tangkey.interop.MainKt")
}
