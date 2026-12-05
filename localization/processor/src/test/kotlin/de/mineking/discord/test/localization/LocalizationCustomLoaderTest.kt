package de.mineking.discord.test.localization

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalizationCustomLoaderTest {
    @Test
    fun `KSP diagnoses a missing loader factory dependency`() = withProcessorFixture {
        configure("fixture")
        Files.writeString(
            root.resolve("build.gradle.kts"),
            "\nksp { arg(\"discord.localization.loaderFactory\", \"missing.Factory\") }\n",
            java.nio.file.StandardOpenOption.APPEND,
        )
        bundle("fixture.test", "Text", "test.text")
        val result = runner().buildAndFail()
        assertTrue(result.output.contains("missing.Factory"), result.output)
        assertTrue(result.output.contains("ksp/kspTest"), result.output)
    }

    @Test
    fun `KSP reports factory initialization failures with the factory name and underlying cause`() = withProcessorFixture {
        configure("fixture")
        Files.writeString(
            root.resolve("build.gradle.kts"),
            "\nksp { arg(\"discord.localization.loaderFactory\", \"loader.Factory\") }\ndependencies { ksp(project(\":loader\")) }\n",
            java.nio.file.StandardOpenOption.APPEND,
        )
        loaderProject()
        write(
            "loader/src/main/kotlin/loader/Factory.kt",
            """
            package loader
            import de.mineking.discord.localization.source.*
            class Factory : CatalogLoaderFactory {
                companion object {
                    init { throw IllegalStateException("missing translation configuration") }
                }
                override fun create(context: CatalogLoaderContext): CatalogLoader = error("Factory must not be created")
            }
            """.trimIndent(),
        )
        bundle("fixture.test", "Text", "test.text")
        val result = runner().buildAndFail()
        val diagnostic = result.output.lineSequence()
            .firstOrNull { it.contains("Cannot load localization catalog") }.orEmpty()
        assertTrue(diagnostic.contains("loader.Factory"), result.output)
        assertTrue(diagnostic.contains("missing translation configuration"), result.output)
    }

    @Test
    fun `KSP loads a separate custom factory once without YAML or directory`() = withProcessorFixture {
        configure("fixture")
        val input = root.resolve("catalog, ü.json")
        Files.writeString(input, "custom input")
        val encodedInput = java.util.Base64.getEncoder().encodeToString(input.toString().toByteArray(Charsets.UTF_8))
        val build = root.resolve("build.gradle.kts")
        Files.writeString(
            build,
            Files.readString(build).replace(
                "arg(\"discord.localization.directory\", layout.projectDirectory.dir(\"localization\").asFile.absolutePath)",
                "arg(\"discord.localization.loaderFactory\", \"loader.Factory\")\narg(\"discord.localization.loaderOption.marker\", layout.projectDirectory.file(\"loads.txt\").asFile.absolutePath)\narg(\"discord.localization.inputs\", \"$encodedInput\")",
            ) + "\ndependencies { ksp(project(\":loader\")) }\n",
        )
        loaderProject()
        write(
            "loader/src/main/kotlin/loader/Factory.kt",
            """
            package loader
            import de.mineking.discord.localization.catalog.TranslationCatalog
            import de.mineking.discord.localization.source.*
            import net.dv8tion.jda.api.interactions.DiscordLocale
            import java.nio.file.*
            class Factory : CatalogLoaderFactory {
                override fun create(context: CatalogLoaderContext): CatalogLoader {
                    check(context.directory == null)
                    check(Files.readString(context.inputs.single()) == "custom input")
                    return CatalogLoader {
                        Files.writeString(Path.of(context.options.getValue("marker")), "load\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
                        TranslationCatalog.Builder()
                            .put(DiscordLocale.ENGLISH_US, "test.first.message", "Hello {user.profile.name}")
                            .put(DiscordLocale.ENGLISH_US, "test.second.message", "Hello {user.profile.name}")
                            .build()
                    }
                }
            }
            """.trimIndent(),
        )
        write(
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.LocalizationBundle
            class Profile(val name: String)
            class User(val profile: Profile)
            @LocalizationBundle interface First { fun message(user: User): String }
            @LocalizationBundle interface Second { fun message(user: User): String }
            """.trimIndent(),
        )
        runner().build()
        assertEquals("load\n", Files.readString(root.resolve("loads.txt")))
        assertFalse(Files.exists(root.resolve("localization")))
        for (name in listOf("First", "Second")) {
            val generated = Files.readString(root.resolve("build/generated/ksp/main/kotlin/fixture/test/${name}_Localization.kt"))
            assertTrue(generated.contains(".profile.name"), generated)
        }
    }
}
