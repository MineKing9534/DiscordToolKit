package de.mineking.discord.test.menu

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.anyCount
import de.mineking.discord.menu.components.atLeast
import de.mineking.discord.menu.components.atMost
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.runtime.MenuRuntime
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals

class CountRangeComponentTest {
    @Test
    fun `message string selects resolve open bounds against their options`() = runTest {
        val ranges: List<Pair<ClosedRange<Int>, IntRange>> = listOf(
            (1..2) to (1..2),
            atLeast(2) to (2..3),
            atMost(2) to (0..2),
            anyCount() to (0..3),
        )
        for ((range, expected) in ranges) {
            val runtime = MenuRuntime()
            val menu = runtime.registerMessageMenu("message-count-range") {
                actionRow {
                    stringSelect(action<List<String>>("select") { }, range = range) {
                        option("a", "A")
                        option("b", "B")
                        option("c", "C")
                    }
                }
            }
            val frame = runtime.create(menu, testMenuContext())
            val select = MessageComponentTree.of(frame.components).findAll(StringSelectMenu::class.java).single()
            assertEquals(expected, select.minValues..select.maxValues)
        }
    }
}
