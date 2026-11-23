plugins {
    id("kotlin")
    id("detekt")
    `java-gradle-plugin`
    id("publish")

    alias(libs.plugins.buildconfig)
}

base {
    archivesName = "discord-toolkit-gradle-plugin"
}

dependencies {
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.ksp.gradle.plugin)
    implementation(libs.jda)
    testImplementation(gradleTestKit())
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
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
