import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("publish")
    id("toolkit-test")
}

dependencies {
    compileOnly(libs.kotlin.compiler.embeddable)
    testImplementation(testFixtures(project(":core")))
}

// Exercise state-reference lowering with the plugin built by this module.
val compilerPluginJar = tasks.jar.flatMap { it.archiveFile }
tasks.named<KotlinCompile>("compileTestKotlin") {
    inputs.file(compilerPluginJar).withPropertyName("compilerPlugin").withPathSensitivity(PathSensitivity.NONE)
    compilerOptions.freeCompilerArgs.add(compilerPluginJar.map { "-Xplugin=${it.asFile.absolutePath}" })
}
