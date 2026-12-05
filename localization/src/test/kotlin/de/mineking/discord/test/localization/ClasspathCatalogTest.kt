package de.mineking.discord.test.localization

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.CatalogNode
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.localization.validation.CatalogValidator
import de.mineking.discord.test.localization.fixtures.CommonText
import de.mineking.discord.test.localization.fixtures.CounterText
import de.mineking.discord.test.localization.fixtures.count
import de.mineking.discord.test.localization.fixtures.userName
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ClasspathCatalogTest {
    private val loader = ClasspathCatalogTest::class.java.classLoader

    @Test
    fun `translation manager loads catalogs from a JAR without directory entries`() = withTemporaryDirectory { root ->
        val paths = loader.getResources("localization/catalog.index").asSequence().flatMap { index ->
            index.openStream().bufferedReader(Charsets.UTF_8).use { it.readLines() }.asSequence()
        }.filter { it.isNotEmpty() }.toSortedSet()
        assertTrue(paths.isNotEmpty())
        val jar = root.resolve("catalogs with spaces.jar")
        JarOutputStream(Files.newOutputStream(jar)).use { output ->
            for (path in paths) {
                output.putNextEntry(JarEntry("bundled-localization/$path"))
                checkNotNull(loader.getResourceAsStream("localization/$path")).use { it.copyTo(output) }
                output.closeEntry()
            }
            output.putNextEntry(JarEntry("bundled-localization/catalog.index"))
            output.write(paths.joinToString("\n", postfix = "\n").toByteArray(Charsets.UTF_8))
            output.closeEntry()
        }
        URLClassLoader(arrayOf(jar.toUri().toURL()), loader).use { resources ->
            val manager = TranslationManager(english, YamlCatalogLoader.resources("bundled-localization", resources), classLoader = resources)
            assertEquals("Hello", manager.bind<CommonText>(english).hello())
            val texts = manager.bind<CounterText>(DiscordLocale.GERMAN) {
                count { 2 }
                userName { "Ada" }
            }
            assertEquals("Zähler von Ada", texts.title())
            assertEquals("2 Einträge", texts.valueLabel())
            manager.reload()
            assertEquals("Hello", manager.bind<CommonText>(DiscordLocale.JAPANESE).hello())
        }
    }

    @Test
    fun `repeated index entries deduplicate within a root but merge disjoint keys across roots`() = withTemporaryDirectory { root ->
        val first = root.resolve("first")
        val second = root.resolve("second")
        for (directory in listOf(first, second)) {
            writeCatalogFile(directory, "catalogs/catalog.index", "en-US/test/example.yml\nen-US/test/example.yml\n")
        }
        writeCatalogFile(first, "catalogs/en-US/test/example.yml", "title: Title\n")
        writeCatalogFile(second, "catalogs/en-US/test/example.yml", "nested:\n  entry: '{name}'\n")
        for (directories in listOf(listOf(first, second), listOf(second, first))) {
            URLClassLoader(directories.map { it.toUri().toURL() }.toTypedArray(), loader).use { resources ->
                CatalogValidator.validate(YamlCatalogLoader.resources("catalogs", resources).load(), schema, english)
            }
        }
    }

    @Test
    fun `same indexed YAML path rejects conflicting keys from distinct classpath roots`() = withTemporaryDirectory { root ->
        val first = root.resolve("first")
        val second = root.resolve("second")
        for ((directory, title) in listOf(first to "First", second to "Second")) {
            writeCatalogFile(directory, "catalogs/catalog.index", "en-US/test/example.yml\n")
            writeCatalogFile(directory, "catalogs/en-US/test/example.yml", "title: $title\n")
        }
        val failures = listOf(listOf(first, second), listOf(second, first)).map { directories ->
            URLClassLoader(directories.map { it.toUri().toURL() }.toTypedArray(), loader).use { resources ->
                assertFailsWith<LocalizationException> { YamlCatalogLoader.resources("catalogs", resources).load() }
            }
        }
        assertTrue(checkNotNull(failures.first().message).contains("Duplicate localization key or conflicting shape 'test.example.title'"))
        assertEquals(failures.first().message, failures.last().message)
    }

    @Test
    fun `indexed files must exist in their own classpath root`() = withTemporaryDirectory { root ->
        val first = root.resolve("first")
        val second = root.resolve("second")
        writeCatalogFile(first, "catalogs/catalog.index", "en-US/test/example.yml\n")
        writeCatalogFile(second, "catalogs/en-US/test/example.yml", "title: Title\n")
        URLClassLoader(arrayOf(first.toUri().toURL(), second.toUri().toURL()), loader).use { resources ->
            val failure = assertFailsWith<LocalizationException> {
                YamlCatalogLoader.resources("catalogs", resources).load()
            }
            assertTrue(checkNotNull(failure.message).contains("Missing indexed localization resource"))
            writeCatalogFile(first, "catalogs/en-US/test/example.yml", "title: Indexed title\n")
            val catalog = YamlCatalogLoader.resources("catalogs", resources).load()
            val message = catalog.locales.getValue(english).node("test.example.title") as CatalogNode.Message
            assertEquals("Indexed title", message.value)
        }
    }

    @Test
    fun `missing resource indexes and invalid indexed paths report packaging errors`() = withTemporaryDirectory { root ->
        val failure = assertFailsWith<IllegalArgumentException> {
            YamlCatalogLoader.resources("missing-localization-catalogs", loader).load()
        }
        assertTrue(checkNotNull(failure.message).contains("process resources"))
        URLClassLoader(arrayOf(root.toUri().toURL()), loader).use { resources ->
            for (path in listOf("../example.yml", "/en-US/test/example.yml", "en-US/../example.yml", "en-US/test/example.txt", "example.yml")) {
                writeCatalogFile(root, "catalogs/catalog.index", "$path\n")
                assertFailsWith<IllegalArgumentException>(path) { YamlCatalogLoader.resources("catalogs", resources).load() }
            }
        }
    }
}
