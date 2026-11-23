import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.jvm")
}

val toolkitRoot = rootProject.layout.projectDirectory.dir(providers.gradleProperty("toolkitRoot").getOrElse("."))
val sharedProperties = providers.fileContents(toolkitRoot.file("gradle.properties")).asText.map { content ->
    Properties().apply { content.reader().use(::load) }
}

group = providers.gradleProperty("group").orElse(sharedProperties.map { it.getProperty("group") }).get()
version = providers.gradleProperty("version").orElse(sharedProperties.map { it.getProperty("version") }).get()

val catalog = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")
kotlin {
    jvmToolchain(catalog.findVersion("jvm").get().requiredVersion.toInt())
}
