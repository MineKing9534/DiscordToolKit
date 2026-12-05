package de.mineking.discord.gradle.localization

import de.mineking.discord.gradle.GradleFixture
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalizationResourcesTest {
    @TempDir
    lateinit var root: Path

    private val project get() = GradleFixture(root)

    @Test
    fun `catalog packaging filters files preserves ordinary resources and replaces stale indexes`() {
        configure("catalogs with spaces", "my.package")
        project.write("catalogs with spaces/en-US/test/old.yml", "title: Old\n")
        project.write("catalogs with spaces/notes.txt", "Not a catalog")
        project.write("src/main/resources/application.properties", "example=true\n")
        runResources()
        val resources = root.resolve("build/resources/main/localization")
        assertEquals("title: Old\n", Files.readString(resources.resolve("en-US/test/old.yml")))
        assertEquals("en-US/test/old.yml\n", Files.readString(resources.resolve("catalog.index")))
        assertFalse(Files.exists(resources.resolve("notes.txt")))
        assertFalse(Files.exists(root.resolve("build/resources/test/localization/catalog.index")))
        assertEquals("example=true\n", Files.readString(root.resolve("build/resources/main/application.properties")))
        Files.delete(root.resolve("catalogs with spaces/en-US/test/old.yml"))
        project.write("catalogs with spaces/en-US/test/new.yml", "title: New\n")
        runResources()
        assertFalse(Files.exists(root.resolve("build/generated/localization/main/localization/en-US/test/old.yml")))
        assertEquals("en-US/test/new.yml\n", Files.readString(root.resolve("build/resources/main/localization/catalog.index")))
        assertTrue(Files.exists(root.resolve("build/resources/main/localization/en-US/test/new.yml")))
    }

    private fun configure(directory: String, basePackage: String) {
        project.write("settings.gradle.kts", "rootProject.name = \"localization-resources\"\n")
        project.write(
            "build.gradle.kts",
            """
            import com.google.devtools.ksp.gradle.KspAATask
            plugins { id("${checkNotNull(System.getProperty("toolkit.test.library.group"))}") }
            discordToolKit {
                localization {
                    loader { directory = layout.projectDirectory.dir("$directory") }
                    resources { directory = layout.projectDirectory.dir("$directory") }
                    basePackage = "$basePackage"
                }
            }
            tasks.register("verifyCatalogConfiguration") {
                doLast {
                    val mainOptions = tasks.named<KspAATask>("kspKotlin").get().kspConfig.processorOptions.get()
                    val testOptions = tasks.named<KspAATask>("kspTestKotlin").get().kspConfig.processorOptions.get()
                    check(mainOptions["discord.localization.directory"] == layout.projectDirectory.dir("$directory").asFile.absolutePath)
                    check(testOptions["discord.localization.directory"] == layout.projectDirectory.dir("$directory").asFile.absolutePath)
                    check(mainOptions["discord.localization.loaderFactory"] == "de.mineking.discord.localization.source.yaml.YamlCatalogLoaderFactory")
                    check(mainOptions["discord.localization.locales"] == "en-US")
                    check(mainOptions["discord.localization.basePackage"] == "$basePackage")
                    check(testOptions["discord.localization.basePackage"] == "$basePackage")
                }
            }
            """.trimIndent(),
        )
    }

    private fun runResources() {
        // Exercise packaging without compiling a consumer or resolving published toolkit dependencies.
        project.runner(
            "processResources",
            "processTestResources",
            "verifyCatalogConfiguration",
            "-x",
            "kspKotlin",
            "-x",
            "kspTestKotlin",
        ).build()
    }
}
