package de.mineking.discord.test.menu.message

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.component
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.linkButton
import de.mineking.discord.menu.message.components.section
import de.mineking.discord.menu.message.components.separator
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NumericComponentTest {
    @Test
    fun `IDs are unique across every layout node static component and reused action binding`() = runTest {
        val received = mutableListOf<Int>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("numeric-tree") {
            val choose = action<ButtonInteractionEvent, Int>("choose") { id -> received += id }
            container {
                text("Heading")
                section(accessory = { button(choose.bind(42), "First") }) { text("Description") }
                actionRow {
                    button(choose.bind(73), "Second")
                    button(Action.None, "None")
                    linkButton("https://example.com", "Link")
                }
                separator()
                component(TextDisplay.of("Raw one").withUniqueId(1))
                component(TextDisplay.of("Raw two").withUniqueId(1))
            }
            component(ActionRow.of(Button.link("https://example.com", "Raw link")).withUniqueId(1))
        }
        val message = runtime.create(menu, testMenuContext())
        val all = MessageComponentTree.of(message.components).findAll(Component::class.java)
        assertEquals(all.size, all.map { it.uniqueId }.distinct().size)
        assertTrue(all.all { it.uniqueId > 0 })
        val buttons = MessageComponentTree.of(message.components).findAll(Button::class.java)
        for (label in listOf("First", "Second")) {
            val button = buttons.single { it.label == label }
            runtime.handle(message.componentIds, button.customId!!, testMenuContext())
        }
        assertEquals(listOf(42, 73), received)
    }
}
