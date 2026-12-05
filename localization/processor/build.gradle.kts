import com.google.devtools.ksp.gradle.KspAATask
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    id("publish")
    id("toolkit-test")
    `java-test-fixtures`
    alias(libs.plugins.ksp)
}

val processorTestPlugins = configurations.create("processorTestPlugins") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named<Usage>(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named<Category>(Category.LIBRARY))
    }
}

dependencies {
    implementation(project(":localization"))

    implementation(libs.jda)
    implementation(libs.kotlinpoet)
    implementation(libs.kotlinpoet.ksp)
    compileOnly(libs.ksp.api)

    testImplementation(gradleTestKit())
    testImplementation(testFixtures(project(":core")))
    add(processorTestPlugins.name, libs.kotlin.gradle.plugin)
    add(processorTestPlugins.name, libs.ksp.gradle.plugin)

    testFixturesApi(project(":localization"))
    testFixturesApi(libs.jda)
    // Only the fixture compilation runs this processor; main must not depend on its own JAR.
    add("kspTestFixtures", project(":localization-processor"))
}

val fixtureCatalogs = layout.projectDirectory.dir("src/testFixtures/resources/localization")
val fixtureOptions = mapOf(
    "discord.localization.basePackage" to "de.mineking.discord",
    "discord.localization.directory" to fixtureCatalogs.asFile.absolutePath,
    "discord.localization.locales" to "en-US",
)

tasks.withType<KspAATask>().configureEach {
    if (name == "kspTestFixturesKotlin") {
        kspConfig.processorOptions.putAll(fixtureOptions)
        kspConfig.incremental.set(false)
        inputs.property("fixtureLocalizationOptions", fixtureOptions)
        inputs.dir(fixtureCatalogs).withPathSensitivity(PathSensitivity.RELATIVE)
    }
}

val fixtureCatalogFiles = fileTree(fixtureCatalogs) { include("**/*.yml", "**/*.yaml") }
tasks.named<ProcessResources>("processTestFixturesResources") {
    doLast {
        val paths = fixtureCatalogFiles.files.map { it.relativeTo(fixtureCatalogs.asFile).invariantSeparatorsPath }.sorted()
        destinationDir.resolve("localization/catalog.index").writeText(paths.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
    }
}

tasks.test {
    inputs.files(processorTestPlugins)
    doFirst {
        systemProperty("toolkit.test.gradle.plugins", processorTestPlugins.asPath)
    }
}
