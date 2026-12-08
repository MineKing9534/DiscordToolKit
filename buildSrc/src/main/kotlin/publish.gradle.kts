import com.vanniktech.maven.publish.GradlePlugin
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.SourcesJar
import de.mineking.discord.build.pathArtifactId
import org.gradle.api.component.AdhocComponentWithVariants
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import java.util.Properties

plugins {
    `java-library`
    id("com.vanniktech.maven.publish")
}

val libraryArtifactId = project.pathArtifactId()

base {
    archivesName = libraryArtifactId
}

val toolkitRoot = rootProject.layout.projectDirectory.dir(providers.gradleProperty("toolkitRoot").getOrElse("."))
val sharedProjectUrl = providers.fileContents(toolkitRoot.file("gradle.properties")).asText.map { content ->
    Properties().apply { content.reader().use(::load) }.getProperty("pomUrl")
}
val projectUrl = providers.gradleProperty("pomUrl").orElse(sharedProjectUrl)
val pomMetadata = listOf(
    "pomLicenseName", "pomLicenseUrl", "pomUrl", "pomDeveloperId", "pomDeveloperName",
).associateWith { if (it == "pomUrl") projectUrl else providers.gradleProperty(it) }
val developerUrl = providers.gradleProperty("pomDeveloperUrl")
val publicationName = "DiscordToolKit2 ${project.name}"
val publicationDescription = "Kotlin Discord bot toolkit: ${project.name} module for typed commands, interactive menus, and localization."

mavenPublishing {
    coordinates(groupId = project.group.toString(), artifactId = libraryArtifactId, version = project.version.toString())
    if (pluginManager.hasPlugin("java-gradle-plugin")) {
        configure(GradlePlugin(javadocJar = JavadocJar.Empty(), sourcesJar = SourcesJar.Sources()))
    } else {
        configure(KotlinJvm(javadocJar = JavadocJar.Empty(), sourcesJar = SourcesJar.Sources()))
    }
    publishToMavenCentral(automaticRelease = false)
    signAllPublications()
}

// Keep fixtures available to project tests without publishing their artifacts or metadata.
plugins.withId("java-test-fixtures") {
    val javaComponent = components.getByName("java") as AdhocComponentWithVariants
    listOf("testFixturesApiElements", "testFixturesRuntimeElements", "testFixturesSourcesElements").forEach { name ->
        configurations.findByName(name)?.let { configuration ->
            javaComponent.withVariantsFromConfiguration(configuration) { skip() }
        }
    }
}

// configureEach also covers Gradle plugin marker publications created later.
publishing.publications.withType<MavenPublication>().configureEach {
    pom {
        name.set(publicationName)
        description.set(publicationDescription)
        url.set(projectUrl)
        licenses {
            license {
                name.set(pomMetadata.getValue("pomLicenseName"))
                url.set(pomMetadata.getValue("pomLicenseUrl"))
            }
        }
        developers {
            developer {
                id.set(pomMetadata.getValue("pomDeveloperId"))
                name.set(pomMetadata.getValue("pomDeveloperName"))
                url.set(developerUrl)
            }
        }
        scm {
            url.set(projectUrl)
            connection.set(projectUrl.map { "scm:git:$it.git" })
            developerConnection.set(projectUrl.map { "scm:git:$it.git" })
        }
    }
}

val validateCentralMetadata = tasks.register("validateCentralMetadata") {
    group = "publishing"
    description = "Validates required public POM metadata before uploading to Maven Central."
    val requiredMetadata = pomMetadata.mapValues { (_, value) -> value.orElse("") }
    inputs.properties(requiredMetadata)
    doLast {
        val missing = requiredMetadata.filterValues { it.get().isBlank() }.keys
        check(missing.isEmpty()) {
            "Missing Maven Central POM metadata: ${missing.joinToString()}. Set these Gradle properties; see docs/publishing.md."
        }
    }
}

// Validate before the plugin prepares an upload (including its credential checks).
tasks.named("prepareMavenCentralPublishing") {
    dependsOn(validateCentralMetadata)
}
tasks.withType<PublishToMavenRepository>().configureEach {
    if (name.endsWith("ToMavenCentralRepository")) {
        dependsOn(validateCentralMetadata)
    }
}
