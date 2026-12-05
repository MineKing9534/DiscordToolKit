package de.mineking.discord.test.localization

import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.localization.fixtures.CounterText
import de.mineking.discord.test.localization.fixtures.count
import de.mineking.discord.test.localization.fixtures.userName
import de.mineking.discord.test.menu.buttonEvent
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.interactions.DiscordLocale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LocalizedMenuTest {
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
