import de.mineking.discord.build.pathArtifactId

allprojects {
    apply(plugin = "kotlin")
    apply(plugin = "detekt")
    apply(plugin = "testlogger")

    repositories {
        mavenCentral()
        maven("https://central.sonatype.com/repository/maven-snapshots/")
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
}

tasks.register("publishAllToMavenCentral") {
    group = "publishing"
    description = "Uploads all subprojects to Central for manual release."
    dependsOn(subprojects.map { "${it.path}:publishToMavenCentral" })
}
tasks.register("publishAllToMavenLocal") {
    group = "publishing"
    description = "Publishes all subprojects to Maven Local."
    dependsOn(subprojects.map { "${it.path}:publishToMavenLocal" })
}

tasks.named("assemble") {
    dependsOn(subprojects.map { "${it.path}:assemble" })
}
