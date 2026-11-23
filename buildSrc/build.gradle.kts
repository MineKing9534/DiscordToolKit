plugins {
    `kotlin-dsl`
}

// This build also supplies conventions to the included toolkit plugin build.
val buildIdentity = buildTreePath.trim(':').replace(':', '-').ifEmpty { "standalone" }
layout.buildDirectory = layout.projectDirectory.dir("build/$buildIdentity")

kotlin {
    jvmToolchain(libs.versions.jvm.get().toInt())
}

repositories {
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.detekt.gradle.plugin)
    implementation(libs.testlogger.gradle.plugin)
    implementation("com.vanniktech.maven.publish:com.vanniktech.maven.publish.gradle.plugin:0.37.0")
}
