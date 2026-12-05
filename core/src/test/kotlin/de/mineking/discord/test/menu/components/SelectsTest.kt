package de.mineking.discord.test.menu.components

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SelectsTest {
    @Test
    fun `empty selects have a disabled dummy option even in an enabled context`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("empty-selects") {
            val noop = action<List<String>>("noop") { }
            actionRow { stringSelect(noop) { } }
            disabledIf(true) {
                disabledIf(false) {
                    actionRow { stringSelect(noop, "Nothing to choose", range = 2..5) { } }
                }
            }
        }
        val message = runtime.create(menu, testMenuContext())
        val selects = MessageComponentTree.of(message.components).findAll(StringSelectMenu::class.java)
        assertEquals(2, selects.size)
        selects.forEach {
            assertTrue(it.isDisabled)
            assertEquals(1, it.options.size)
            assertTrue(it.options.single().label.isNotBlank())
            assertTrue(it.options.single().value.isNotBlank())
            assertEquals(1, it.minValues)
            assertEquals(1, it.maxValues)
        }
        assertEquals("Nothing to choose", selects.last().placeholder)
    }
}
