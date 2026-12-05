package de.mineking.discord.test.localization

import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.MessageSchema
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.localization.validation.CatalogValidator
import net.dv8tion.jda.api.interactions.DiscordLocale
import org.junit.jupiter.api.io.TempDir
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test

class LocalizationResourcePathTest {
    private val stems = listOf("with space", "with#hash", "with?query", "with%20literal", "grüße日本語")

    @Test
    fun `indexed filesystem resource names preserve literal special characters`(@TempDir directory: Path) {
        for ((index, stem) in stems.withIndex()) {
            val root = directory.resolve("root-$index")
            val resource = "en-US/test/$stem.yml"
            val file = root.resolve("localization/$resource")
            Files.createDirectories(file.parent)
            Files.writeString(file, "hello: Hello\n")
            Files.writeString(root.resolve("localization/catalog.index"), "$resource\n")

            URLClassLoader(arrayOf(root.toUri().toURL()), null).use { loader ->
                val catalog = YamlCatalogLoader.resources(classLoader = loader).load()
                CatalogValidator.validate(catalog, schema(stem), DiscordLocale.ENGLISH_US)
            }
        }
    }

    @Test
    fun `indexed jar resources preserve special characters in archive and entry names`(@TempDir directory: Path) {
        val jar = directory.resolve("a?b#c%.jar")
        JarOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(JarEntry("localization/catalog.index"))
            output.write(stems.joinToString("\n", postfix = "\n") { "en-US/test/$it.yml" }.toByteArray(Charsets.UTF_8))
            output.closeEntry()
            for (stem in stems) {
                output.putNextEntry(JarEntry("localization/en-US/test/$stem.yml"))
                output.write("hello: Hello\n".toByteArray(Charsets.UTF_8))
                output.closeEntry()
            }
        }

        URLClassLoader(arrayOf(jar.toUri().toURL()), null).use { loader ->
            val catalog = YamlCatalogLoader.resources(classLoader = loader).load()
            for (stem in stems) {
                CatalogValidator.validate(catalog, schema(stem), DiscordLocale.ENGLISH_US)
            }
        }
    }

    private fun schema(stem: String) = BundleSchema(
        "test.$stem",
        emptyList(),
        listOf(MessageSchema("hello", "hello")),
    )
}
