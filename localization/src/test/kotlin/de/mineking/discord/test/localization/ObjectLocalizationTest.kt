package de.mineking.discord.test.localization

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.test.localization.fixtures.DefaultProfile
import de.mineking.discord.test.localization.fixtures.DisplayProfile
import de.mineking.discord.test.localization.fixtures.DisplayValue
import de.mineking.discord.test.localization.fixtures.JavaProfile
import de.mineking.discord.test.localization.fixtures.ObjectText
import de.mineking.discord.test.localization.fixtures.Profile
import de.mineking.discord.test.localization.fixtures.ProfileTone
import de.mineking.discord.test.localization.fixtures.actor
import net.dv8tion.jda.api.entities.Member
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ObjectLocalizationTest {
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
        assertEquals("Hello, Grace!", texts().welcome(member))
        assertEquals("123", texts().identity(member))
        assertEquals("Enabled", texts().boolean(JavaProfile()))
        assertEquals("https://example.invalid", texts().acronym(JavaProfile()))
    }

    @Test
    fun `property values retain nested plural select choice number and date formatting`() {
        val profile = Profile()
        val en = texts()
        val de = texts(DiscordLocale.GERMAN)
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
        val text = texts()
        assertEquals("formal: selected", text.objectValue(DisplayValue()))
        assertEquals("FORMAL: selected", text.enumValue(ProfileTone.FORMAL))
        assertEquals("formal: selected / FORMAL: selected", text.terminalProperties(DisplayProfile()))
        assertEquals("formal: object", text.dynamicValue(DisplayValue()))
        assertEquals("FORMAL: enum", text.dynamicValue(ProfileTone.FORMAL))
        assertEquals("null: other", text.dynamicValue(null))
    }

    @Test
    fun `dynamic objects and enums do not become numeric plural or date inputs`() {
        val text = texts()
        val numericText = object {
            override fun toString(): String = "42"
        }
        assertFailsWith<IllegalArgumentException> { text.dynamicNumber(numericText) }
        assertFailsWith<IllegalArgumentException> { text.dynamicPlural(ProfileTone.FORMAL) }
        assertFailsWith<IllegalArgumentException> { text.dynamicDate(DisplayValue()) }
        assertEquals("42", text.dynamicNumber(42))
        assertEquals("2 items", text.dynamicPlural(2))
        assertEquals("2000-01-02", text.dynamicDate(java.time.Instant.parse("2000-01-02T12:00:00Z")))
    }

    @Test
    fun `throwing and null platform getters fail with message and property context`() {
        val text = texts()
        val failure = assertFailsWith<LocalizationException> { text.broken(Profile()) }
        assertTrue(checkNotNull(failure.message).contains("test.localization.fixtures.objectText.broken"))
        assertTrue(checkNotNull(failure.message).contains("user.broken"))
        assertTrue(checkNotNull(failure.cause?.message).contains("Unavailable name"))
        val nullFailure = assertFailsWith<LocalizationException> { text.platform(JavaProfile()) }
        assertTrue(checkNotNull(nullFailure.message).contains("user.name"))
        assertTrue(checkNotNull(nullFailure.message).contains("test.localization.fixtures.objectText.platform"))
    }

    @Test
    fun `reload can reuse generated paths but rejects new paths atomically`() = withFixtureCatalog { copy ->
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

    private fun texts(locale: DiscordLocale = english): ObjectText =
        TranslationManager(english, YamlCatalogLoader.resources()).bind<ObjectText>(locale) { actor { Profile() } }
}
