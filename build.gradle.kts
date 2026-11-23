import de.mineking.discord.build.pathArtifactId

allprojects {
    apply(plugin = "kotlin")
    apply(plugin = "detekt")
    apply(plugin = "testlogger")

    repositories {
        mavenCentral()
    }

    // Register every workspace path before any consumer can resolve its dependencies.
    val libraryGroup = group.toString()
    configurations.configureEach {
        resolutionStrategy.dependencySubstitution {
            rootProject.subprojects.forEach { libraryProject ->
                substitute(module("$libraryGroup:${libraryProject.pathArtifactId()}"))
                    .using(project(libraryProject.path))
            }
        }
    }
}

tasks.named("check") {
    dependsOn(subprojects.map { "${it.path}:check" })
    dependsOn(gradle.includedBuild("discord-toolkit-gradle-plugin").task(":check"))
}

tasks.register("publishAllToMavenCentral") {
    group = "publishing"
    description = "Uploads the five libraries and included Gradle plugin to Central for manual release."
    dependsOn(
        ":core:publishToMavenCentral",
        ":extensions:publishToMavenCentral",
        ":localization:publishToMavenCentral",
        ":localization:processor:publishToMavenCentral",
        ":compiler-plugin:publishToMavenCentral",
    )
    dependsOn(gradle.includedBuild("discord-toolkit-gradle-plugin").task(":publishToMavenCentral"))
}
tasks.register("publishAllToMavenLocal") {
    group = "publishing"
    dependsOn(
        ":core:publishToMavenLocal",
        ":extensions:publishToMavenLocal",
        ":localization:publishToMavenLocal",
        ":localization:processor:publishToMavenLocal",
        ":compiler-plugin:publishToMavenLocal",
    )
    dependsOn(gradle.includedBuild("discord-toolkit-gradle-plugin").task(":publishToMavenLocal"))
}

tasks.named("assemble") {
    dependsOn(subprojects.map { "${it.path}:assemble" })
    dependsOn(gradle.includedBuild("discord-toolkit-gradle-plugin").task(":assemble"))
}
