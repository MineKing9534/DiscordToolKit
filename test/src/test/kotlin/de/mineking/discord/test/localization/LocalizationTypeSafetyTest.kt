package de.mineking.discord.test.localization

import de.mineking.discord.test.compileConsumer
import org.intellij.lang.annotations.Language
import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class LocalizationTypeSafetyTest {
    @Test
    fun `generated bindings accept only correctly typed providers and expose read only strings`() {
        val (valid, diagnostics) = compile(
            """
            val texts = translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { count { 1 }; userName { "Ada" } }
            val title: String = texts.title()
            val count: Int = texts.count
            val removal: String = texts.confirmRemoval(itemName = "X")
            val objects = translations.bind<ObjectText>(DiscordLocale.ENGLISH_US) { actor { Profile() } }
            val nested: String = objects.nested(Profile())
            val singleton: String = objects.singleton(DefaultProfile)
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, valid, diagnostics)
        for (source in listOf(
            """translations.bind<ObjectText>(DiscordLocale.ENGLISH_US) { actor { "Ada" } }""",
            """val t = translations.bind<ObjectText>(DiscordLocale.ENGLISH_US) { actor { Profile() } }; t.nested("Ada")""",
            """translations.bind<CommonText>(java.util.Locale.US)""",
            """translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { count(1) }""",
            """translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { count { "one" } }""",
            """translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { userName { 1 } }""",
            """translations.bind<CommonText>(DiscordLocale.ENGLISH_US) { count { 1 } }""",
            """val t = translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { count { 1 }; userName { "Ada" } }; t.count = 2""",
            """val t = translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { count { 1 }; userName { "Ada" } }; t.missing()""",
            """val t = translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { count { 1 }; userName { "Ada" } }; t.confirmRemoval(1)""",
            """val t = translations.bind<CounterText>(DiscordLocale.ENGLISH_US) { count { 1 }; userName { "Ada" } }; t.confirmRemoval()""",
        )) {
            val (result, errors) = compile(source)
            assertNotEquals(ExitCode.OK, result, "Unexpectedly compiled: $source\n$errors")
        }
    }

    @Test
    fun `localized values preserve bundle typing and provider only configuration`() {
        val (result, diagnostics) = compile(
            """
            val text: de.mineking.discord.LocalizedString = translations.localized<CommonText> { hello() }
            val countText = translations.localized<CounterText>(
                configure = { count { 2 }; userName { "Ada" } },
            ) { valueLabel() }
            val label: String = countText.defaultValue
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
        for (source in listOf(
            """translations.localized<CommonText> { 42 }""",
            """translations.localized<CounterText>(configure = { count { "two" }; userName { "Ada" } }) { valueLabel() }""",
        )) {
            val (invalid, errors) = compile(source)
            assertNotEquals(ExitCode.OK, invalid, "Unexpectedly compiled: $source\n$errors")
        }
    }

    private fun compile(@Language("kotlin") body: String): Pair<ExitCode, String> {
        return compileConsumer(
            """
            import de.mineking.discord.localization.*
            import de.mineking.discord.localization.runtime.TranslationManager
            import de.mineking.discord.test.localization.fixtures.*
            import net.dv8tion.jda.api.interactions.DiscordLocale
            fun consumer(translations: TranslationManager) { $body }
            """.trimIndent(),
        )
    }
}
