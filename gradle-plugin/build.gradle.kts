plugins {
    `java-gradle-plugin`
    id("publish")
    id("toolkit-test")

    alias(libs.plugins.buildconfig)
}

dependencies {
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.ksp.gradle.plugin)
    implementation(libs.jda)
    testImplementation(gradleTestKit())
}

// TestKit consumers resolve the metadata directory without relying on build output paths.
configurations.create("testKitMetadataElements") {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named<Usage>("toolkit-plugin-test-metadata"))
    }
    outgoing.artifact(layout.buildDirectory.dir("pluginUnderTestMetadata")) {
        builtBy(tasks.named("pluginUnderTestMetadata"))
    }
}

gradlePlugin {
    plugins.create("discordToolKit") {
        id = project.group.toString()
        implementationClass = "de.mineking.discord.gradle.DiscordToolKitPlugin"
        displayName = "DiscordToolKit"
        description = "Configures optional DiscordToolKit compiler support and localization."
    }
}

buildConfig {
    packageName("de.mineking.discord.gradle")
    className("DiscordToolKitBuildConfig")
    useKotlinOutput()

    buildConfigField("LibraryGroup", project.group.toString())
    buildConfigField("LibraryVersion", project.version.toString())
    buildConfigField("JvmVersion", libs.versions.jvm.get().toInt())
}
