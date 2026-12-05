package de.mineking.discord.test.localization

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.runtime.BundleBinding
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.markdown.markdown
import de.mineking.discord.test.localization.fixtures.CommonText
import de.mineking.discord.test.localization.fixtures.CounterText
import de.mineking.discord.test.localization.fixtures.GenericText
import de.mineking.discord.test.localization.fixtures.GroupText
import de.mineking.discord.test.localization.fixtures.LabelBox
import de.mineking.discord.test.localization.fixtures.Labelled
import de.mineking.discord.test.localization.fixtures.NestedBundles
import de.mineking.discord.test.localization.fixtures.ObjectText
import de.mineking.discord.test.localization.fixtures.OtherLabel
import de.mineking.discord.test.localization.fixtures.Profile
import de.mineking.discord.test.localization.fixtures.actor
import de.mineking.discord.test.localization.fixtures.count
import de.mineking.discord.test.localization.fixtures.site
import de.mineking.discord.test.localization.fixtures.userName
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TranslationManagerTest {
    @Test
    fun `bindings are read only live provider backed locale scoped and support inherited parameters`() {
        val translations = TranslationManager(english, YamlCatalogLoader.resources())
        var count = 1
        val texts = translations.bind<CounterText>(german) {
            count { count }
            userName { "Ada" }
        }
        assertEquals("Zähler von Ada", texts.title())
        assertEquals("1 Eintrag", texts.valueLabel())
        count = 3
        assertEquals(3, texts.count)
        assertEquals("3 Einträge", texts.valueLabel())
        assertEquals("X aus dem Zähler von Ada entfernen?", texts.confirmRemoval("X"))
        assertEquals("Erhöhen", texts.incrementLabel())
        assertEquals("Hallo", translations.bind<CommonText>(german).hello())
        assertEquals("Verschachtelt", translations.bind<NestedBundles.Text>(german).hello())

        var evaluations = 0
        val repeated = translations.bind<CounterText>(english) {
            count { ++evaluations }
            userName { "Ada" }
        }
        assertEquals(0, evaluations)
        assertEquals("1/1", repeated.repeated())
        assertEquals("2/2", repeated.repeated())
        assertEquals(2, evaluations)
    }

    @Test
    fun `message groups resolve local parameters flatten catalog paths and retain default helpers`() {
        var siteReads = 0
        val text = TranslationManager(english, YamlCatalogLoader.resources()).bind<GroupText>(german) {
            site {
                siteReads++
                "Discord"
            }
        }
        val block = text.block("Welcome")
        assertEquals("Welcome", block.title)
        assertEquals("Welcome bei Discord", block.heading())
        assertEquals(1, siteReads)
        assertEquals("# Welcome bei Discord\nshort Beschreibung für Welcome", block.render())
        assertEquals("Welcome — Ada: unterzeichnet von Ada", block.footer("Ada").render())
    }

    @Test
    fun `generic group and factory types preserve nullable and parameterized values`() {
        val text = TranslationManager(english, YamlCatalogLoader.resources()).bind<GenericText>(english)
        val group = text.group(listOf("one", "two"))
        assertEquals(listOf("one", "two"), group.details)
        assertEquals("Details: [one, two]", group.description())
        assertEquals("Value: [three]", group.echo(listOf("three")))
        assertEquals("1,234", group.number(1234))
        assertEquals("2", text.listSize(listOf("one", "two")))
        assertEquals("42", text.nullableNumber(42))
        assertEquals("null", text.nullableNumber(null))

        val nullable = text.group<String?>(null)
        assertNull(nullable.details)
        assertEquals("Details: null", nullable.description())

        val named = text.named(object : Labelled {
            override val label = "bound property"
            override val nullableLabel: String? = null
        })
        assertEquals("Label: bound property null", named.description())
        assertEquals("Box: parameterized property null", text.boxed(LabelBox("parameterized property", 42)).description())
        val multi = text.multi(object : Labelled, OtherLabel {
            override val label = "first bound"
            override val nullableLabel: String? = null
            override val secondLabel = "second bound"
        })
        assertEquals("Other: second bound", multi.description())
    }

    @Test
    fun `nullable selects choose null without changing plain numeric or date formatting`() {
        val text = TranslationManager(english, YamlCatalogLoader.resources()).bind<GenericText>(english)
        assertEquals("**HeXO profile:** *Not connected*", text.nullableSelect(null))
        val profile = markdown { link(".mineking", "https://example.com") }
        assertEquals("**HeXO profile:** [.mineking](<https://example.com>)", text.nullableSelect(profile))
        assertEquals("Missing / null / original", text.nullableMixed(null, "original"))
        assertEquals("42 / 42 / original", text.nullableMixed(42, "original"))
        assertEquals("Missing / null", text.nullableDate(null))
        assertEquals("Present / 2000-01-02", text.nullableDate(Instant.parse("2000-01-02T12:00:00Z")))
        val details = LabelBox("Profile", 42)
        assertEquals("{value, select} Missing label absent / again absent", text.nullableNested(null, details))
        assertEquals("{value, select} 2 items / again present", text.nullableNested(2, details))

        var reads = 0
        var value: String? = null
        val labelled = object : Labelled {
            override val label = "Profile"
            override val nullableLabel: String?
                get() {
                    reads++
                    return value
                }
        }
        val group = text.named(labelled)
        assertEquals("Missing", group.selected())
        assertEquals(1, reads)
        value = ".mineking"
        assertEquals(".mineking", group.selected())
        assertEquals(2, reads)
    }

    @Test
    fun `missing and duplicate providers fail before a bundle can be returned and captured builders are frozen`() {
        val translations = TranslationManager(english, YamlCatalogLoader.resources())
        assertFailsWith<IllegalArgumentException> { translations.bind<CounterText>(english) { userName { "Ada" } } }
        assertFailsWith<IllegalArgumentException> {
            translations.bind<CounterText>(english) {
                count { 1 }
                count { 2 }
                userName { "Ada" }
            }
        }
        lateinit var configuration: BundleBinding<CounterText>
        val texts = translations.bind<CounterText>(english) {
            configuration = this
            count { 1 }
            userName { "Ada" }
        }
        assertFailsWith<IllegalStateException> { configuration.count { 4 } }
        assertEquals(1, texts.count)
    }

    @Test
    fun `missing locales fall back but present incomplete bundles fail`() = withFixtureCatalog { copy ->
        Files.delete(copy.resolve("de/test/localization/fixtures/counterText.yml"))
        Files.delete(copy.resolve("de/test/localization/fixtures/counterText/buttons.yml"))
        val translations = TranslationManager(english, YamlCatalogLoader.directory(copy))
        assertEquals("Hello", translations.bind<CommonText>(DiscordLocale.JAPANESE).hello())
        assertEquals("Hello", translations.bind<CommonText>(DiscordLocale.UNKNOWN).hello())
        assertFailsWith<IllegalArgumentException> { TranslationManager(DiscordLocale.UNKNOWN, YamlCatalogLoader.resources()) }
        assertFailsWith<IllegalArgumentException> { TranslationManager(DiscordLocale.JAPANESE, YamlCatalogLoader.resources()) }
        val texts = translations.bind<CounterText>(german) {
            count { 1 }
            userName { "Ada" }
        }
        assertEquals("Ada's counter", texts.title())
        Files.writeString(copy.resolve("de/test/localization/fixtures/counterText.yml"), "title: German only\n")
        val failure = assertFailsWith<LocalizationException> { TranslationManager(english, YamlCatalogLoader.directory(copy)) }
        assertTrue(checkNotNull(failure.message).contains("Incomplete bundle"))
    }

    @Test
    fun `MF1 formatting and parallel bindings preserve locale parameters and formatter state`() {
        val translations = TranslationManager(english, YamlCatalogLoader.resources())
        val en = translations.bind<CounterText>(english) {
            count { 2 }
            userName { "Ada" }
        }
        assertEquals("2nd", en.rank(2))
        assertEquals("Ada and one other", en.party())
        Executors.newFixedThreadPool(4).use { executor ->
            val calls = (1..40).map { value ->
                Callable {
                    val locale = if (value % 2 == 0) english else german
                    val texts = translations.bind<CounterText>(locale) {
                        count { value }
                        userName { "User$value" }
                    }
                    assertEquals("$value/$value", texts.repeated())
                    assertEquals(if (locale == english) "1.50" else "1,50", texts.amount(1.5))
                    val profile = Profile()
                    val objects = translations.bind<ObjectText>(english) { actor { profile } }
                    assertEquals("Ada/Ada", objects.repeated())
                    assertEquals(1, profile.reads)
                }
            }
            executor.invokeAll(calls).forEach { it.get() }
        }
    }
}
