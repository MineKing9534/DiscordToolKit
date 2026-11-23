package de.mineking.discord.test.localization

import de.mineking.discord.LocalizedString
import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.runtime.BundleBinding
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.markdown.markdown
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.localization.fixtures.CommonText
import de.mineking.discord.test.localization.fixtures.CounterText
import de.mineking.discord.test.localization.fixtures.DefaultProfile
import de.mineking.discord.test.localization.fixtures.DisplayProfile
import de.mineking.discord.test.localization.fixtures.DisplayValue
import de.mineking.discord.test.localization.fixtures.GenericText
import de.mineking.discord.test.localization.fixtures.GroupText
import de.mineking.discord.test.localization.fixtures.JavaProfile
import de.mineking.discord.test.localization.fixtures.LabelBox
import de.mineking.discord.test.localization.fixtures.Labelled
import de.mineking.discord.test.localization.fixtures.NestedBundles
import de.mineking.discord.test.localization.fixtures.ObjectText
import de.mineking.discord.test.localization.fixtures.OtherLabel
import de.mineking.discord.test.localization.fixtures.Profile
import de.mineking.discord.test.localization.fixtures.ProfileTone
import de.mineking.discord.test.localization.fixtures.actor
import de.mineking.discord.test.localization.fixtures.count
import de.mineking.discord.test.localization.fixtures.site
import de.mineking.discord.test.localization.fixtures.userName
import de.mineking.discord.test.menu.buttonEvent
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.Member
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LocalizationRuntimeTest {
    // TranslationManagerTest
    private val directory = Path.of("localization")
    private val english = DiscordLocale.ENGLISH_US
    private val german = DiscordLocale.GERMAN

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
        assertEquals("**HeXO profile:** [.mineking](https://example.com)", text.nullableSelect(profile))
        assertEquals("Missing / null / original", text.nullableMixed(null, "original"))
        assertEquals("42 / 42 / original", text.nullableMixed(42, "original"))
        assertEquals("Missing / null", text.nullableDate(null))
        assertEquals("Present / 2000-01-02", text.nullableDate(Instant.parse("2000-01-02T12:00:00Z")))
        val details = LabelBox("Profile", 42)
        assertEquals("{value, select} Missing label absent / again absent", text.nullableNested(null, details))
        assertEquals("{value, select} 1 item / again present", text.nullableNested(1, details))
        assertEquals("{value, select} 2 items / again present", text.nullableNested(2, details))
    }

    @Test
    fun `nullable property selects read their terminal property only once`() {
        val text = TranslationManager(english, YamlCatalogLoader.resources()).bind<GenericText>(english)
        var reads = 0
        var value: String? = null
        val details = object : Labelled {
            override val label = "Profile"
            override val nullableLabel: String?
                get() {
                    reads++
                    return value
                }
        }
        val group = text.named(details)
        assertEquals("Missing", group.selected())
        assertEquals(1, reads)
        value = ".mineking"
        assertEquals(".mineking", group.selected())
        assertEquals(2, reads)
    }

    @Test
    fun `MF1 supports plurals select ordinal choice quoting dates and locale number formatting`() {
        val translations = TranslationManager(english, YamlCatalogLoader.resources())
        val en = translations.bind<CounterText>(english) {
            count { 2 }
            userName { "Ada" }
        }
        val de = translations.bind<CounterText>(german) {
            count { 2 }
            userName { "Ada" }
        }
        assertEquals("2 items", en.valueLabel())
        assertEquals("2 Einträge", de.valueLabel())
        assertEquals("1.50", en.amount(1.5))
        assertEquals("1,50", de.amount(1.5))
        assertEquals("2nd", en.rank(2))
        assertEquals("2.", de.rank(2))
        assertEquals("Dear Ada", en.address("formal"))
        assertEquals("Hi Ada", en.address("casual"))
        assertEquals("Enabled", en.enabled(true))
        assertEquals("Disabled", en.enabled(false))
        assertEquals("none", en.choice(0))
        assertEquals("many", en.choice(3))
        assertEquals("{X} and '", en.quoted("X"))
        assertEquals("context argument", en.echo("context argument"))
        assertEquals("Ada and one other", en.party())
        assertEquals("2000-01-02", en.stamp(Instant.parse("2000-01-02T12:00:00Z")))
    }

    @Test
    fun `providers are evaluated once per message even for repeated placeholders`() {
        val translations = TranslationManager(english, YamlCatalogLoader.resources())
        var evaluations = 0
        val texts = translations.bind<CounterText>(english) {
            count { ++evaluations }
            userName { "Ada" }
        }
        assertEquals(0, evaluations)
        assertEquals("1/1", texts.repeated())
        assertEquals(1, evaluations)
        assertEquals("2/2", texts.repeated())
        assertEquals(2, evaluations)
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
    fun `unavailable locales use the entire complete default bundle`() {
        val translations = TranslationManager(english, YamlCatalogLoader.resources())
        val texts = translations.bind<CounterText>(DiscordLocale.JAPANESE) {
            count { 2 }
            userName { "Ada" }
        }
        assertEquals("Ada's counter", texts.title())
        assertEquals("2 items", texts.valueLabel())
        assertEquals("1.50", texts.amount(1.5))
    }

    @Test
    fun `missing locales fall back but present incomplete bundles fail`() = translationManagerWithCatalog { copy ->
        Files.delete(copy.resolve("de/test/localization/fixtures/counterText.yml"))
        Files.delete(copy.resolve("de/test/localization/fixtures/counterText/buttons.yml"))
        val translations = TranslationManager(english, YamlCatalogLoader.directory(copy))
        assertEquals("Hello", translations.bind<CommonText>(DiscordLocale.JAPANESE).hello())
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
    fun `unknown Discord locales fall back but cannot be the default`() {
        val translations = TranslationManager(DiscordLocale.ENGLISH_US, YamlCatalogLoader.resources())
        assertEquals("Hello", translations.bind<CommonText>(DiscordLocale.UNKNOWN).hello())
        assertFailsWith<IllegalArgumentException> { TranslationManager(DiscordLocale.UNKNOWN, YamlCatalogLoader.resources()) }
    }

    @Test
    fun `default bundles must exist even when another locale is complete`() {
        assertFailsWith<IllegalArgumentException> { TranslationManager(DiscordLocale.JAPANESE, YamlCatalogLoader.resources()) }
    }

    @Test
    fun `reload is atomic and existing bindings retain their catalog snapshot`() = translationManagerWithCatalog { copy ->
        val translations = TranslationManager(english, YamlCatalogLoader.directory(copy))
        val old = translations.bind<CommonText>(english)
        Files.writeString(copy.resolve("en-US/test/localization/fixtures/commonText.yml"), "hello: Updated\n")
        translations.reload()
        assertEquals("Hello", old.hello())
        assertEquals("Updated", translations.bind<CommonText>(english).hello())
        Files.writeString(copy.resolve("en-US/test/localization/fixtures/commonText.yml"), "{}\n")
        assertFailsWith<LocalizationException> { translations.reload() }
        assertEquals("Updated", translations.bind<CommonText>(english).hello())
    }

    @Test
    fun `parallel bindings and MF1 calls do not share locale parameters or mutable formatter state`() {
        val translations = TranslationManager(english, YamlCatalogLoader.resources())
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
                }
            }
            executor.invokeAll(calls).forEach { it.get() }
        }
    }

    private fun translationManagerWithCatalog(block: (Path) -> Unit) {
        val copy = Files.createTempDirectory("translation-manager-test")
        try {
            Files.walk(directory).use { paths ->
                paths.forEach { source ->
                    val target = copy.resolve(directory.relativize(source).toString())
                    if (Files.isDirectory(source)) Files.createDirectories(target) else Files.copy(source, target)
                }
            }
            block(copy)
        } finally {
            copy.toFile().deleteRecursively()
        }
    }

    // LocalizedStringTest

    @Test
    fun `manually built text copies translations and provides a default without localization services`() {
        val overrides = mutableMapOf(german to "Hallo")
        val text = LocalizedString("Hello", overrides)
        overrides[german] = "Changed"
        assertEquals("Hallo", text[german])
        assertEquals("Hello", text[DiscordLocale.JAPANESE])
        assertEquals("Hello", text[DiscordLocale.UNKNOWN])
        assertEquals(LocalizedString("Hello", mapOf(german to "Hallo")), text)
        assertFailsWith<UnsupportedOperationException> {
            (text.translations as MutableMap<DiscordLocale, String>)[german] = "Changed"
        }
        assertFailsWith<IllegalArgumentException> {
            LocalizedString("Hello", mapOf(DiscordLocale.UNKNOWN to "Invalid"))
        }
    }

    @Test
    fun `localized collects all available bundle translations and respects the manager default`() = localizedStringWithCatalog { directory ->
        // Every discovered bundle needs a complete catalog for the manager's default locale.
        val englishCatalogs = directory.resolve(english.locale)
        Files.walk(englishCatalogs).use { paths ->
            paths.filter { Files.isRegularFile(it) }.forEach { path ->
                val target = directory.resolve(german.locale).resolve(englishCatalogs.relativize(path))
                if (!Files.exists(target)) {
                    Files.createDirectories(target.parent)
                    Files.copy(path, target)
                }
            }
        }
        val text = TranslationManager(german, YamlCatalogLoader.directory(directory)).localized<CommonText> { hello() }
        assertEquals("Hallo", text.defaultValue)
        assertEquals(mapOf(english to "Hello", german to "Hallo"), text.translations)
        assertEquals("Hallo", text[DiscordLocale.JAPANESE])
    }

    @Test
    fun `shared providers retain typed configuration and localized results are immutable snapshots`() {
        var count = 2
        val manager = TranslationManager(english, YamlCatalogLoader.resources())
        val text = manager.localized<CounterText>(
            configure = {
                count { count }
                userName { "Ada" }
            },
        ) { valueLabel() }
        count = 4
        assertEquals("2 items", text.defaultValue)
        assertEquals("2 Einträge", text[german])
        assertFailsWith<IllegalArgumentException> { manager.localized<CounterText> { valueLabel() } }
    }

    @Test
    fun `a reload during evaluation cannot mix catalog versions between locales`() = localizedStringWithCatalog { directory ->
        val manager = TranslationManager(english, YamlCatalogLoader.directory(directory))
        var reloaded = false
        val old = manager.localized<CommonText> {
            if (!reloaded) {
                Files.writeString(directory.resolve("en-US/test/localization/fixtures/commonText.yml"), "hello: Updated\n")
                Files.writeString(directory.resolve("de/test/localization/fixtures/commonText.yml"), "hello: Aktualisiert\n")
                manager.reload()
                reloaded = true
            }
            hello()
        }
        assertEquals("Hello", old.defaultValue)
        assertEquals("Hallo", old[german])
        val fresh = manager.localized<CommonText> { hello() }
        assertEquals("Updated", fresh.defaultValue)
        assertEquals("Aktualisiert", fresh[german])
        Files.writeString(directory.resolve("de/test/localization/fixtures/commonText.yml"), "{}\n")
        assertFailsWith<LocalizationException> { manager.reload() }
        assertEquals(fresh, manager.localized<CommonText> { hello() })
    }

    @Test
    fun `unavailable bundle locales are not invented from other bundles`() = localizedStringWithCatalog { directory ->
        Files.delete(directory.resolve("de/test/localization/fixtures/commonText.yml"))
        val manager = TranslationManager(english, YamlCatalogLoader.directory(directory))
        val text = manager.localized(CommonText::class.java) { hello() }
        assertEquals(mapOf(english to "Hello"), text.translations)
        assertEquals("Hello", text[german])
    }

    private fun localizedStringWithCatalog(block: (Path) -> Unit) {
        val copy = Files.createTempDirectory("localized-string-test")
        try {
            val source = Path.of("localization")
            Files.walk(source).use { paths ->
                paths.forEach { path ->
                    val target = copy.resolve(source.relativize(path).toString())
                    if (Files.isDirectory(path)) Files.createDirectories(target) else Files.copy(path, target)
                }
            }
            block(copy)
        } finally {
            copy.toFile().deleteRecursively()
        }
    }

    // ObjectLocalizationTest

    @Test
    fun `object parameters shared providers inherited properties and Kotlin objects are supported`() {
        val manager = TranslationManager(english, YamlCatalogLoader.resources())
        val profile = Profile()
        var evaluations = 0
        val texts = manager.bind<ObjectText>(english) {
            actor {
                evaluations++
                profile
            }
        }
        assertSame(profile, texts.actor)
        assertEquals("Ada", texts.title())
        assertEquals("Ada/Ada", texts.repeated())
        assertEquals(2, profile.reads)
        assertEquals(0, profile.toneReads)
        assertEquals(3, evaluations)
        assertEquals("Default", texts.singleton(DefaultProfile))
    }

    @Test
    fun `JDA JavaBean getters are resolved without runtime reflection`() {
        val member = Proxy.newProxyInstance(Member::class.java.classLoader, arrayOf(Member::class.java)) { _, method, _ ->
            when (method.name) {
                "getEffectiveName" -> "Grace"
                "getId" -> "123"
                else -> error("Unexpected method: ${method.name}")
            }
        } as Member
        assertEquals("Hello, Grace!", objectLocalizationTexts().welcome(member))
        assertEquals("123", objectLocalizationTexts().identity(member))
        assertEquals("Enabled", objectLocalizationTexts().boolean(JavaProfile()))
        assertEquals("https://example.invalid", objectLocalizationTexts().acronym(JavaProfile()))
    }

    @Test
    fun `property values retain nested plural select choice number and date formatting`() {
        val profile = Profile()
        val en = objectLocalizationTexts()
        val de = objectLocalizationTexts(DiscordLocale.GERMAN)
        assertEquals("Ada: 2 items", en.nested(profile))
        assertEquals("1.50", en.amount(profile))
        assertEquals("1,50", de.amount(profile))
        assertEquals("formal", de.title())
        assertEquals("2000-01-02", en.stamp(profile))
        assertEquals("many", en.choice(profile))
        assertEquals("Dear Ada", en.select(profile))
        assertEquals("{user.missing} / Ada / ' / user.missing", en.quoted(profile))
        assertEquals("Ada/X/Y", en.alias(profile, "X", "Y"))
    }

    @Test
    fun `objects use toString and enums use name for plain and select including terminal properties`() {
        val text = objectLocalizationTexts()
        assertEquals("formal: selected", text.objectValue(DisplayValue()))
        assertEquals("FORMAL: selected", text.enumValue(ProfileTone.FORMAL))
        assertEquals("formal: selected / FORMAL: selected", text.terminalProperties(DisplayProfile()))
        assertEquals("formal: object", text.dynamicValue(DisplayValue()))
        assertEquals("FORMAL: enum", text.dynamicValue(ProfileTone.FORMAL))
        assertEquals("null: other", text.dynamicValue(null))
    }

    @Test
    fun `dynamic objects and enums do not become numeric plural or date inputs`() {
        val text = objectLocalizationTexts()
        val numericText = object {
            override fun toString(): String = "42"
        }
        for (value in listOf(numericText, DisplayValue(), ProfileTone.FORMAL)) {
            assertFailsWith<IllegalArgumentException> { text.dynamicNumber(value) }
            assertFailsWith<IllegalArgumentException> { text.dynamicPlural(value) }
            assertFailsWith<IllegalArgumentException> { text.dynamicDate(value) }
        }
        assertEquals("42", text.dynamicNumber(42))
        assertEquals("2 items", text.dynamicPlural(2))
        assertEquals("2000-01-02", text.dynamicDate(java.time.Instant.parse("2000-01-02T12:00:00Z")))
        assertEquals("2000-01-02", text.dynamicDate(java.util.Date.from(java.time.Instant.parse("2000-01-02T12:00:00Z"))))
    }

    @Test
    fun `getter failures include the message key and property path`() {
        val text = objectLocalizationTexts()
        val failure = assertFailsWith<LocalizationException> { text.broken(Profile()) }
        assertTrue(checkNotNull(failure.message).contains("test.localization.fixtures.objectText.broken"))
        assertTrue(checkNotNull(failure.message).contains("user.broken"))
        assertTrue(checkNotNull(failure.cause?.message).contains("Unavailable name"))
    }

    @Test
    fun `null Java platform property values fail with context`() {
        val text = objectLocalizationTexts()
        val failure = assertFailsWith<LocalizationException> { text.platform(JavaProfile()) }
        assertTrue(checkNotNull(failure.message).contains("user.name"))
        assertTrue(checkNotNull(failure.message).contains("test.localization.fixtures.objectText.platform"))
    }

    @Test
    fun `reload can reuse generated paths but rejects new paths atomically`() = objectLocalizationWithCatalog { copy ->
        val manager = TranslationManager(english, YamlCatalogLoader.directory(copy))
        val old = manager.bind<ObjectText>(english) { actor { Profile() } }
        val file = copy.resolve("en-US/test/localization/fixtures/objectText.yml")
        val original = Files.readString(file)
        Files.writeString(file, original.replace("title: \"{actor.effectiveName}\"", "title: \"Updated {actor.effectiveName}\""))
        manager.reload()
        assertEquals("Ada", old.title())
        assertEquals("Updated Ada", manager.bind<ObjectText>(english) { actor { Profile() } }.title())
        Files.writeString(file, original.replace("title: \"{actor.effectiveName}\"", "title: \"{actor.tone}\""))
        manager.reload()
        assertEquals("formal", manager.bind<ObjectText>(english) { actor { Profile() } }.title())
        Files.writeString(file, original.replace("{actor.effectiveName}", "{actor.active}"))
        val failure = assertFailsWith<LocalizationException> { manager.reload() }
        assertTrue(checkNotNull(failure.message).contains("rebuild"))
        assertEquals("formal", manager.bind<ObjectText>(english) { actor { Profile() } }.title())
    }

    @Test
    fun `concurrent property formatting does not share resolved values or formatter state`() {
        val manager = TranslationManager(english, YamlCatalogLoader.resources())
        Executors.newFixedThreadPool(4).use { executor ->
            val calls = (1..20).map {
                Callable {
                    val profile = Profile()
                    val text = manager.bind<ObjectText>(english) { actor { profile } }
                    assertEquals("Ada/Ada", text.repeated())
                    assertEquals(1, profile.reads)
                }
            }
            executor.invokeAll(calls).forEach { it.get() }
        }
    }

    private fun objectLocalizationTexts(locale: DiscordLocale = english): ObjectText =
        TranslationManager(english, YamlCatalogLoader.resources()).bind<ObjectText>(locale) { actor { Profile() } }

    private fun objectLocalizationWithCatalog(block: (Path) -> Unit) {
        val copy = Files.createTempDirectory("object-catalog")
        try {
            Files.walk(directory).use { paths ->
                paths.forEach { source ->
                    val target = copy.resolve(directory.relativize(source).toString())
                    if (Files.isDirectory(source)) {
                        Files.createDirectories(target)
                    } else {
                        Files.copy(source, target)
                    }
                }
            }
            block(copy)
        } finally {
            copy.toFile().deleteRecursively()
        }
    }

    // LocalizedMenuTest
    @Test
    fun `locale bound bundles work in reconstructed menus without retaining translated state`() = runTest {
        val translations = TranslationManager(DiscordLocale.ENGLISH_US, YamlCatalogLoader.resources())
        fun MenuRuntime.definition() = registerMessageMenu("localized-counter") {
            var count by state("count", 1)
            val locale = interaction?.userLocale ?: translations.defaultLocale
            val texts = translations.bind<CounterText>(locale) {
                count { count }
                userName { "Ada" }
            }
            val increment = action("increment") { count++ }
            text(texts.valueLabel())
            actionRow { button(increment, texts.incrementLabel()) }
        }
        val runtime = MenuRuntime()
        val menu = runtime.definition()
        val german = testMenuContext(buttonEvent(DiscordLocale.GERMAN))
        val first = runtime.create(menu, german)
        assertEquals(
            "1 Eintrag",
            MessageComponentTree.of(first.components).findAll(TextDisplay::class.java).single().content,
        )
        val restarted = MenuRuntime()
        restarted.definition()
        val updated = assertIs<MenuResult.Updated>(
            restarted.handle(first.componentIds, first.customIds.single(), german),
        ).message
        val tree = MessageComponentTree.of(updated.components)
        assertEquals("2 Einträge", tree.findAll(TextDisplay::class.java).single().content)
        assertEquals("Erhöhen", tree.findAll(Button::class.java).single().label)
    }
}
