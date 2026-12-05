package de.mineking.discord.test.menu.components

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ComponentContextTest {
    @Test
    fun `disabled scopes compose and false does not reenable controls`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("disabled") {
            val noop = action<GenericInteractionCreateEvent, Unit>("noop") { }
            disabledIf(true) {
                container {
                    actionRow {
                        button(noop, "Inherited")
                        disabledIf(true) { button(noop, "Still inherited") }
                        disabledIf(false) { button(noop, "False scope") }
                        button(noop, "False flag", disabled = false)
                        button(noop, "Restored parent")
                    }
                    actionRow { stringSelect(action<List<String>>("select") { }) { option("one", "One") } }
                    component(ActionRow.of(Button.link("https://example.com", "Raw")))
                }
            }
            disabledIf(false) { actionRow { button(noop, "Outside") } }
        }
        val message = runtime.create(menu, testMenuContext())
        val tree = MessageComponentTree.of(message.components)
        val flags = tree.findAll(Button::class.java).associate { it.label to it.isDisabled }
        assertEquals(
            mapOf(
                "Inherited" to true,
                "Still inherited" to true,
                "False scope" to true,
                "False flag" to true,
                "Restored parent" to true,
                "Raw" to true,
                "Outside" to false,
            ),
            flags,
        )
        assertTrue(tree.findAll(StringSelectMenu::class.java).single().isDisabled)
    }
}
