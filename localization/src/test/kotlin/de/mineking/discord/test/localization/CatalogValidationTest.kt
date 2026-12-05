package de.mineking.discord.test.localization

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.ArgumentSchema
import de.mineking.discord.localization.catalog.ArgumentType
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.MessageSchema
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.localization.validation.CatalogValidator
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CatalogValidationTest {
    @Test
    fun `empty nested sections and scalar bundle roots cannot silently use fallback`() = withTemporaryDirectory { root ->
        writeCatalogFile(root, "en-US/test/example.yml", "title: Title\nnested:\n  entry: '{name}'\n")
        writeCatalogFile(root, "de/test/example.yml", "Not a bundle mapping\n")
        assertFailsWith<LocalizationException> { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english) }
        Files.delete(root.resolve("de/test/example.yml"))
        writeCatalogFile(root, "de/test/example/nested.yml", "{}\n")
        assertFailsWith<LocalizationException> { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english) }
    }

    @Test
    fun `schema declarations reject overlapping parameter names and duplicate message identities`() {
        assertFailsWith<IllegalArgumentException> {
            BundleSchema(
                "test.example",
                listOf(ArgumentSchema("name", ArgumentType.String)),
                listOf(
                    MessageSchema("title", "title", listOf(ArgumentSchema("name", ArgumentType.String))),
                ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BundleSchema("test.example", emptyList(), listOf(MessageSchema("title", "same"), MessageSchema("other", "same")))
        }
    }

    @Test
    fun `path discovery respects ICU syntax and includes every locale`() = withTemporaryDirectory { root ->
        writeCatalogFile(
            root,
            "en-US/test/objects.yml",
            "message: \"'{user.quoted}' {user.count, choice, 0.5#user.literal|1.0#{user.name}}\"\n",
        )
        writeCatalogFile(root, "de/test/objects.yml", "message: '{user.second}'\n")
        assertEquals(
            setOf("user.count", "user.name", "user.second"),
            CatalogValidator.propertyPaths(YamlCatalogLoader.directory(root).load(), objectSchema()).getValue("message"),
        )
    }

    @Test
    fun `required and default validation collect locale failures and enforce completeness`() = withTemporaryDirectory { root ->
        writeCatalogFile(root, "en-US/test/example.yml", "title: '{unknown}'\n")
        writeCatalogFile(root, "de/test/example.yml", "title: '{count, plural, one {broken}}'\nnested:\n  entry: No name\n")
        val loaded = YamlCatalogLoader.directory(root).load()
        val failure = assertFailsWith<LocalizationException> {
            CatalogValidator.validate(loaded, schema, listOf(english, DiscordLocale.GERMAN, DiscordLocale.FRENCH, DiscordLocale.UNKNOWN))
        }
        val text = checkNotNull(failure.message)
        for (expected in listOf(
            "Unknown MF1 argument 'unknown'",
            "en-US",
            "missing 'test.example.nested.entry'",
            "Invalid ICU MF1 message 'test.example.title' for de",
            "Unused function arguments",
            "Missing bundle 'test.example' for fr",
            "cannot contain UNKNOWN",
        )) {
            assertTrue(text.contains(expected), text)
        }
        writeCatalogFile(root, "de/test/example.yml", "title: '{other}'\nnested:\n  entry: No name\n")
        val defaultFailure = assertFailsWith<LocalizationException> {
            CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english)
        }
        val defaultText = checkNotNull(defaultFailure.message)
        for (expected in listOf(
            "Unknown MF1 argument 'unknown'",
            "Unknown MF1 argument 'other'",
            "for de",
            "missing 'test.example.nested.entry'",
            "Unused function arguments",
            "Missing complete default bundle 'test.example' for en-US",
        )) {
            assertTrue(defaultText.contains(expected), defaultText)
        }
    }

    @Test
    fun `similarly named bundles do not count as the required namespace`() = withTemporaryDirectory { root ->
        writeCatalogFile(root, "en-US/test/examples.yml", "title: Title\n")
        val loaded = YamlCatalogLoader.directory(root).load()

        val present = assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema) }
        assertEquals("No translations exist for bundle 'test.example'", present.message)
        val required = assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema, listOf(english)) }
        assertEquals("Missing bundle 'test.example' for en-US", required.message)
    }

    @Test
    fun `path discovery collects syntax errors across messages and locales`() = withTemporaryDirectory { root ->
        writeCatalogFile(root, "en-US/test/example.yml", "title: '{broken'\nnested:\n  entry: '{name.first}'\n")
        writeCatalogFile(root, "de/test/example.yml", "title: '{broken'\nnested:\n  entry: '{alsoBroken'\n")
        val loaded = YamlCatalogLoader.directory(root).load()
        val failure = assertFailsWith<LocalizationException> { CatalogValidator.propertyPaths(loaded, schema) }
        val text = checkNotNull(failure.message)
        for (expected in listOf(
            "'test.example.title' for en-US",
            "'test.example.title' for de",
            "'test.example.nested.entry' for de",
        )) {
            assertTrue(text.contains(expected), text)
        }
        val errors = mutableListOf<LocalizationException>()
        val paths = CatalogValidator.propertyPaths(loaded, schema, errors::add)
        assertEquals(1, errors.size)
        assertEquals(setOf("name.first"), paths.getValue("entry"))
        assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema, english) }
    }

    @Test
    fun `YAML loading collects malformed files invalid leaves and duplicates`() = withTemporaryDirectory { root ->
        writeCatalogFile(root, "de/broken.yml", "message: [\n")
        writeCatalogFile(root, "en-US/test/example.yml", "title: 123\nnullValue: null\nnested:\n  entry: A\n")
        writeCatalogFile(root, "en-US/test/example/nested.yml", "entry: B\nother: false\n")
        writeCatalogFile(root, "invalid/test.yml", "message: Test\n")
        writeCatalogFile(root, "en-US/duplicate.yml", "title: A\ntitle: B\n")
        writeCatalogFile(root, "en-US/unsafe.yml", "title: !!java/object:java.lang.Object {}\n")
        writeCatalogFile(root, "en-US/nonstring-key.yml", "1: A\n")
        val failure = assertFailsWith<LocalizationException> { YamlCatalogLoader.directory(root).load() }
        val text = checkNotNull(failure.message)
        for (expected in listOf(
            "broken.yml",
            "duplicate.yml",
            "unsafe.yml",
            "nonstring-key.yml",
            "test.example.title",
            "test.example.nullValue",
            "Duplicate localization key or conflicting shape 'test.example.nested.entry'",
            "test.example.nested.other",
            "Unsupported Discord locale directory",
        )) {
            assertTrue(text.contains(expected), text)
        }
    }

    private fun objectSchema() = BundleSchema(
        "test.objects",
        emptyList(),
        listOf(MessageSchema("message", "message", listOf(ArgumentSchema("user", ArgumentType.Object)))),
    )
}
