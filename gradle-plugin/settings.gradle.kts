pluginManagement {
    includeBuild("../buildSrc") {
        name = "discord-conventions"
    }

    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs.create("libs") {
        from(files("../gradle/libs.versions.toml"))
    }
}

rootProject.name = "discord-toolkit-gradle-plugin"
