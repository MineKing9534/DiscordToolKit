plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Supplies local artifacts and build settings to isolated compiler and Gradle TestKit consumers.
val compilerPluginForTests = configurations.create("compilerPluginForTests") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

val toolkitArtifactsForTests = configurations.create("toolkitArtifactsForTests") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    add(compilerPluginForTests.name, project(":compiler-plugin"))
    add(toolkitArtifactsForTests.name, project(":core"))
    add(toolkitArtifactsForTests.name, project(":extensions"))
    add(toolkitArtifactsForTests.name, project(":compiler-plugin"))
    testRuntimeOnly(files(rootProject.layout.projectDirectory.dir("gradle-plugin/build/pluginUnderTestMetadata")))
}

val catalog = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")

tasks.test {
    useJUnitPlatform()
    // Keep exception identity assertions independent of coroutine debug stacktrace copies.
    systemProperty("kotlinx.coroutines.stacktrace.recovery", "false")
    inputs.files(compilerPluginForTests, toolkitArtifactsForTests)
    dependsOn(compilerPluginForTests, toolkitArtifactsForTests)
    doFirst {
        systemProperty("toolkit.test.compiler.plugin", compilerPluginForTests.singleFile.absolutePath)
        systemProperty("toolkit.test.artifacts", toolkitArtifactsForTests.asPath)
    }
    systemProperty("toolkit.test.library.group", project.group.toString())
    systemProperty("toolkit.test.library.version", project.version.toString())
    dependsOn(gradle.includedBuild("discord-toolkit-gradle-plugin").task(":pluginUnderTestMetadata"))

    systemProperty("menu.test.classpath", sourceSets.test.get().runtimeClasspath.asPath)
    systemProperty("toolkit.test.jvm.target", catalog.findVersion("jvm").get().requiredVersion)
    systemProperty("toolkit.test.gradle.home", checkNotNull(gradle.gradleHomeDir).absolutePath)
    systemProperty("toolkit.test.gradle.user.home", gradle.gradleUserHomeDir.absolutePath)
}
