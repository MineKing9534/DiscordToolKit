plugins {
    id("kotlin")
    id("detekt")
    id("testlogger")
    alias(libs.plugins.kotlin.serialization)
    id("dev.mineking.discord.toolkit")
    id("toolkit-testing")
}

dependencies {
    implementation("${project.group}:extensions:${project.version}")
    implementation(libs.jda)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.core)

    runtimeOnly(libs.logback)

    testImplementation(gradleTestKit())
}

discordToolKit {
    core {
        stateReferences = true
    }

    localization {
        basePackage = "de.mineking.discord"
        resources { directory = layout.projectDirectory.dir("localization") }
    }
}
