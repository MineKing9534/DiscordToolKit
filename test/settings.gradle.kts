pluginManagement {
    includeBuild("../buildSrc") {
        name = "discord-conventions"
    }
    includeBuild("..") {
        name = "discord-toolkit-plugin"
    }
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://central.sonatype.com/repository/maven-snapshots/")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven("https://central.sonatype.com/repository/maven-snapshots/")
    }
    versionCatalogs.create("libs") {
        from(files("../gradle/libs.versions.toml"))
    }
}

rootProject.name = "discord-toolkit-test"

// Include the root once for plugin resolution and once for project dependency substitution.
includeBuild("..") {
    name = "discord-toolkit"
    dependencySubstitution {
        val group = java.util.Properties().apply {
            file("../gradle.properties").inputStream().use(::load)
        }.getProperty("group")
        listOf("core", "extensions", "localization", "compiler-plugin").forEach {
            substitute(module("$group:$it")).using(project(":$it"))
        }
        substitute(module("$group:localization-processor")).using(project(":localization-processor"))
        substitute(module("$group:gradle-plugin")).using(project(":gradle-plugin"))
    }
}
