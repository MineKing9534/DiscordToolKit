package de.mineking.discord.test.localization

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.test.localization.fixtures.CommonText
import de.mineking.discord.test.localization.fixtures.CounterText
import de.mineking.discord.test.localization.fixtures.count
import de.mineking.discord.test.localization.fixtures.userName
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalizedBindingsTest {
    @Test
    fun `localized collects all available bundle translations and respects the manager default`() = withFixtureCatalog { directory ->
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
    fun `a reload during evaluation cannot mix catalog versions between locales`() = withFixtureCatalog { directory ->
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
    fun `unavailable bundle locales are not invented from other bundles`() = withFixtureCatalog { directory ->
        Files.delete(directory.resolve("de/test/localization/fixtures/commonText.yml"))
        val manager = TranslationManager(english, YamlCatalogLoader.directory(directory))
        val text = manager.localized(CommonText::class.java) { hello() }
        assertEquals(mapOf(english to "Hello"), text.translations)
        assertEquals("Hello", text[german])
    }
}
