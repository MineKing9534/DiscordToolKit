plugins {
    alias(libs.plugins.kotlin.serialization)
    id("dev.mineking.discord.toolkit")
    id("toolkit-testing")
}

dependencies {
    implementation(project(":extensions"))
    implementation(libs.jda)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.core)

    runtimeOnly(libs.logback)

    testRuntimeOnly(project(":localization:processor"))
    testImplementation(gradleTestKit())
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotlin.compiler.embeddable)
    testImplementation(libs.trove4j)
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
