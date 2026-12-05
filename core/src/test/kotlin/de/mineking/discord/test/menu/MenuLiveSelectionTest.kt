package de.mineking.discord.test.menu

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.components.userSelect
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.plus
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.User
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MenuLiveSelectionTest {
    @Test
    fun `restart and repeated selections read live values and retain state`() = runTest {
        val received = mutableListOf<List<String>>()
        fun MenuRuntime.definition() = registerMessageMenu("live-select") {
            var selected by state("selected", emptyList<String>())
            val choose = action<List<String>>("choose") { values ->
                received += values
                selected = values
            }
            renderOnly {
                repeat(2) {
                    actionRow {
                        stringSelect(choose, range = 0..2) {
                            option("one", "One", default = "one" in selected)
                            option("two", "Two", default = "two" in selected)
                        }
                    }
                }
            }
        }
        val initialRuntime = MenuRuntime()
        val initial = initialRuntime.create(initialRuntime.definition(), testMenuContext())
        val restarted = MenuRuntime()
        restarted.definition()
        val updated = assertIs<MenuResult.Updated>(
            restarted.handle(
                initial.componentIds.reversed(),
                initial.customIds.last(),
                testMenuContext(stringSelectEvent(listOf("one", "two"))),
            ),
        ).message
        val selects = MessageComponentTree.of(updated.components).findAll(StringSelectMenu::class.java)
        assertEquals(2, selects.size)
        selects.forEach { select -> assertEquals(listOf("one", "two"), select.options.filter { it.isDefault }.map { it.value }) }
        val cleared = assertIs<MenuResult.Updated>(
            restarted.handle(
                updated.componentIds,
                updated.customIds.first(),
                testMenuContext(stringSelectEvent(emptyList())),
            ),
        ).message
        MessageComponentTree.of(cleared.components).findAll(StringSelectMenu::class.java).forEach { select ->
            assertTrue(select.options.none { it.isDefault })
        }
        assertEquals(listOf(listOf("one", "two"), emptyList()), received)
    }

    @Test
    fun `entity selections combine with persisted captures without serializing entities`() = runTest {
        val user = testUser()
        val received = mutableListOf<Pair<Int, List<User>>>()
        fun MenuRuntime.definition() = registerMessageMenu("partial-users") {
            val choose = action<Pair<Int, List<User>>>("choose") { received += it }
            val grouped = choose.bindPartial(42) { id: Int, users: List<User> -> id to users }
            actionRow { userSelect(grouped) }
        }
        val first = MenuRuntime()
        val frame = first.create(first.definition(), testMenuContext())
        val restarted = MenuRuntime()
        restarted.definition()
        restarted.handle(frame.componentIds, frame.customIds.single(), testMenuContext(entitySelectEvent(listOf(user))))
        assertEquals(42, received.single().first)
        assertSame(user, received.single().second.single())
    }
}
