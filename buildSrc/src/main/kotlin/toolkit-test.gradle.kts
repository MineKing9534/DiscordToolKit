plugins {
    id("org.jetbrains.kotlin.jvm")
}

val catalog = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    testImplementation(catalog.findLibrary("kotlin-test-junit5").get())
    testImplementation(catalog.findLibrary("kotlinx-coroutines-test").get())
    testRuntimeOnly(catalog.findLibrary("junit-jupiter-engine").get())
    testRuntimeOnly(catalog.findLibrary("junit-platform-launcher").get())
}

tasks.test {
    useJUnitPlatform()
    // Keep exception identity assertions independent of coroutine debug stacktrace copies.
    systemProperty("kotlinx.coroutines.stacktrace.recovery", "false")
    systemProperty("toolkit.test.library.group", project.group.toString())
    systemProperty("toolkit.test.library.version", project.version.toString())
    systemProperty("toolkit.test.jvm.target", catalog.findVersion("jvm").get().requiredVersion)
    systemProperty("toolkit.test.gradle.home", checkNotNull(gradle.gradleHomeDir).absolutePath)
    systemProperty("toolkit.test.gradle.user.home", gradle.gradleUserHomeDir.absolutePath)
    doFirst {
        systemProperty("menu.test.classpath", sourceSets.test.get().runtimeClasspath.asPath)
    }
}
