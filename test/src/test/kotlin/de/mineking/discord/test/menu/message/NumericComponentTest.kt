package de.mineking.discord.test.menu.message

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.linkButton
import de.mineking.discord.menu.message.components.section
import de.mineking.discord.menu.message.components.separator
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NumericComponentTest {
    @Test
    fun `only action bindings including inert actions consume toolkit IDs`() = runTest {
        val received = mutableListOf<Int>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("numeric-tree") {
            val choose = action<ButtonInteractionEvent, Int>("choose") { id -> received += id }
            container {
                section(accessory = { button(choose.bind(42), "First") }) { text("Description") }
                text("Heading")
                actionRow {
                    button(choose.bind(73), "Second")
                    button(Action.None, "None")
                    linkButton("https://example.com", "Link")
                }
                separator()
                component(TextDisplay.of("Raw one").withUniqueId(1))
                component(TextDisplay.of("Raw two").withUniqueId(2))
            }
            component(ActionRow.of(Button.link("https://example.com", "Raw link")).withUniqueId(3))
        }
        val message = runtime.create(menu, testMenuContext())
        val tree = MessageComponentTree.of(message.components)
        val buttons = tree.findAll(Button::class.java)
        assertEquals(1, tree.findAll(TextDisplay::class.java).single { it.content == "Raw one" }.uniqueId)
        assertEquals(2, tree.findAll(TextDisplay::class.java).single { it.content == "Raw two" }.uniqueId)
        assertEquals(3, tree.findAll(ActionRow::class.java).last().uniqueId)
        assertEquals(3, message.componentIds.size)
        // Static nodes and layouts do not consume bound-component positions.
        assertEquals(1, buttons.single { it.label == "First" }.uniqueId and 0x3F)
        assertEquals(2, buttons.single { it.label == "Second" }.uniqueId and 0x3F)
        assertEquals(3, buttons.single { it.label == "None" }.uniqueId and 0x3F)
        for (label in listOf("First", "Second")) {
            val button = buttons.single { it.label == label }
            runtime.handle(message.componentIds, button.customId!!, testMenuContext())
        }
        assertEquals(listOf(42, 73), received)
    }

    @Test
    fun `reused bindings emit in final tree order even when registration order differs`() = runTest {
        val received = mutableListOf<Int>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("numeric-registration-order") {
            val choose = action<ButtonInteractionEvent, Int>("choose") { received += it }
            container {
                val layout = this
                section(accessory = { button(choose.bind(42), "Accessory") }) {
                    text("Description")
                    // Append to the enclosing layout before the section itself is appended.
                    // Section content only accepts text, not a second action component.
                    layout.actionRow { button(choose.bind(73), "Row") }
                }
            }
        }
        repeat(2) { _ ->
            val message = runtime.create(menu, testMenuContext())
            val tree = MessageComponentTree.of(message.components)
            val buttons = tree.findAll(Button::class.java)
            assertEquals(listOf("Row", "Accessory"), buttons.map { it.label })
            val registered = listOf("Accessory", "Row").map { label -> buttons.single { it.label == label } }
            // Each preparation restarts ordinals in child-first final tree order.
            assertEquals(listOf(2, 1), registered.map { it.uniqueId and 0x3F })
            // The row is the first payload carrier even though the accessory callback ran first.
            assertEquals(listOf(1, 2), message.componentIds.map { it.uniqueId and 0x3F })
            assertFalse(checkNotNull(registered[0].customId).startsWith("dk."))
            assertTrue(checkNotNull(registered[1].customId).startsWith("dk."))
            for (button in registered) {
                assertEquals(
                    MenuResult.Unchanged,
                    runtime.handle(message.componentIds.reversed(), checkNotNull(button.customId), testMenuContext()),
                )
            }
        }
        assertEquals(listOf(42, 73, 42, 73), received)
    }
}
