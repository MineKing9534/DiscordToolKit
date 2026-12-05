package de.mineking.discord.test.localization

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.CatalogNode
import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.source.CatalogLoader
import de.mineking.discord.localization.validation.CatalogValidator
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogTreeTest {
    @Test
    fun `custom nested tree snapshots inputs and validates messages`() {
        val leaves = linkedMapOf<String, CatalogNode>("entry" to CatalogNode.Message("{name}"))
        val children = linkedMapOf<String, CatalogNode>(
            "title" to CatalogNode.Message("Title"),
            "nested" to CatalogNode.Section(leaves),
        )
        val root = CatalogNode.Section(mapOf("test" to CatalogNode.Section(mapOf("example" to CatalogNode.Section(children)))))
        val locales = linkedMapOf(english to root)
        val catalog = CatalogLoader { TranslationCatalog(locales) }.load()
        leaves.clear()
        children.clear()
        locales.clear()
        CatalogValidator.validate(catalog, schema, english)
        assertEquals(CatalogNode.Message("{name}"), root.node("test.example.nested.entry"))
        assertEquals(emptySet(), CatalogValidator.propertyPaths(catalog, schema).getValue("entry"))
        assertNull(root.node("test.example.title.child"))
        assertNull(root.node("test.examples"))
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog(mapOf(DiscordLocale.UNKNOWN to CatalogNode.Section(emptyMap())))
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().section(DiscordLocale.UNKNOWN, "test.example")
        }
    }

    @Test
    fun `explicit empty bundles differ from absent and dotted sibling namespaces`() {
        fun builder() = TranslationCatalog.Builder()
            .put(english, "test.example.title", "Title")
            .put(english, "test.example.nested.entry", "{name}")
        val absent = builder().section(DiscordLocale.GERMAN, "test.examples").build()
        CatalogValidator.validate(absent, schema, english)
        assertNull(absent.locales.getValue(DiscordLocale.GERMAN).node("test.example"))
        val explicit = builder().section(DiscordLocale.GERMAN, "test.example").build()
        val section = explicit.locales.getValue(DiscordLocale.GERMAN).node("test.example") as CatalogNode.Section
        assertTrue(section.children.isEmpty())
        val error = assertFailsWith<LocalizationException> { CatalogValidator.validate(explicit, schema, english) }
        assertTrue(error.message.orEmpty().contains("Incomplete bundle 'test.example' for de"))
        val missing = assertFailsWith<LocalizationException> {
            CatalogValidator.validate(absent, schema, listOf(english, DiscordLocale.GERMAN))
        }
        assertTrue(missing.message.orEmpty().contains("Missing bundle 'test.example' for de"))
        val nested = builder().section(DiscordLocale.GERMAN, "test.example.nested").build()
        assertFailsWith<LocalizationException> { CatalogValidator.validate(nested, schema, english) }
    }

    @Test
    fun `tree builders reject duplicates conflicting shapes and invalid segments`() {
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().put(english, "a", "A").put(english, "a", "B")
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().put(english, "a", "A").section(english, "a")
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().put(english, "a", "A").put(english, "a.b", "B")
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().section(english, "a").put(english, "a", "A")
        }
        for (path in listOf("", ".a", "a.", "a..b")) {
            assertFailsWith<IllegalArgumentException> { TranslationCatalog.Builder().section(english, path) }
            assertFailsWith<IllegalArgumentException> { TranslationCatalog.Builder().put(english, path, "A") }
        }
        for (name in listOf("", "a.b")) {
            assertFailsWith<IllegalArgumentException> { CatalogNode.Section(mapOf(name to CatalogNode.Message("A"))) }
        }
    }

    @Test
    fun `catalog views and loader context options are immutable snapshots`() {
        val builder = TranslationCatalog.Builder().put(english, "test.example.title", "Title")
            .section(english, "test.empty")
        val catalog = builder.build()
        builder.put(english, "test.example.other", "Later")
        val root = catalog.locales.getValue(english)
        assertEquals(CatalogNode.Message("Title"), root.node("test.example.title"))
        assertNull(root.node("test.example.other"))
        assertEquals(CatalogNode.Message("Later"), builder.build().locales.getValue(english).node("test.example.other"))
        assertFailsWith<UnsupportedOperationException> {
            (catalog.locales as MutableMap).clear()
        }
        for (section in listOf(root, root.node("test.example") as CatalogNode.Section, root.node("test.empty") as CatalogNode.Section)) {
            assertFailsWith<UnsupportedOperationException> { (section.children as MutableMap).clear() }
        }
        val options = linkedMapOf("source" to "original")
        val input = java.nio.file.Path.of("catalog, ü.json")
        val inputs = mutableListOf(input)
        val context = de.mineking.discord.localization.source.CatalogLoaderContext(options = options, inputs = inputs)
        inputs.clear()
        assertEquals(listOf(input), context.inputs)
        assertFailsWith<UnsupportedOperationException> { (context.inputs as MutableList).clear() }
        assertTrue(de.mineking.discord.localization.source.CatalogLoaderContext().inputs.isEmpty())
        options["source"] = "changed"
        assertEquals("original", context.options["source"])
        assertFailsWith<UnsupportedOperationException> { (context.options as MutableMap).clear() }
        assertFailsWith<IllegalArgumentException> {
            de.mineking.discord.localization.source.yaml.YamlCatalogLoaderFactory().create(context)
        }
    }
}
