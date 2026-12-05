plugins {
    id("toolkit-test")
}

// Supplies local artifacts and build settings to isolated compiler and Gradle TestKit consumers.
val toolkitArtifactsForTests = configurations.create("toolkitArtifactsForTests") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

val pluginMetadataForTests = configurations.create("pluginMetadataForTests") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named<Usage>("toolkit-plugin-test-metadata"))
    }
}

dependencies {
    val coordinates = project.group.toString()
    val libraryVersion = project.version.toString()
    listOf("core", "extensions", "compiler-plugin").forEach {
        add(toolkitArtifactsForTests.name, "$coordinates:$it:$libraryVersion")
    }
    add(pluginMetadataForTests.name, "$coordinates:gradle-plugin:$libraryVersion")
    testRuntimeOnly(files(pluginMetadataForTests))
}

tasks.test {
    inputs.files(toolkitArtifactsForTests)
    doFirst {
        val artifacts = toolkitArtifactsForTests
        val compilerPlugin = artifacts.single { it.name == "compiler-plugin-${project.version}.jar" }
        systemProperty("toolkit.test.compiler.plugin", compilerPlugin.absolutePath)
        systemProperty("toolkit.test.artifacts", artifacts.asPath)
    }
}
