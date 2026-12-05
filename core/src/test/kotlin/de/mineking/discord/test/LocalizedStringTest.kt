package de.mineking.discord.test

import de.mineking.discord.LocalizedString
import net.dv8tion.jda.api.interactions.DiscordLocale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalizedStringTest {
    @Test
    fun `manually built text copies translations and provides a default without localization services`() {
        val german = DiscordLocale.GERMAN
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
}
