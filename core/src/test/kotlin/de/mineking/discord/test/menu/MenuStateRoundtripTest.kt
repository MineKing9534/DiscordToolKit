package de.mineking.discord.test.menu

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.MutableState
import de.mineking.discord.menu.state.State
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class MenuStateRoundtripTest {
    private fun RenderedMessage.stateText(): String =
        MessageComponentTree.of(components).findAll(TextDisplay::class.java).single().content

    @Test
    fun `value access mutable delegates and read only delegates share one initialized slot across restart`() = runTest {
        var initializations = 0
        val observed = mutableListOf<Int>()
        fun MenuRuntime.definition() = registerMessageMenu<Int>("state-aliases") {
            val shared: MutableState<Int> = state(
                "stable",
                fromInput {
                    initializations++
                    input
                },
            )
            var first by shared
            var second by shared
            val readOnly: State<Int> = shared
            val third by readOnly
            val increment = action("increment") {
                first++
                observed += second
                second++
                observed += shared.value
                shared.value++
                observed += third
                var callbackAlias by shared
                callbackAlias++
                observed += first
            }
            text("$first/$second/$third/${shared.value}")
            actionRow { button(increment, "Increment") }
        }
        val original = MenuRuntime()
        val before = original.definition()
        val initial = original.create(before, 4, testMenuContext())
        assertEquals("4/4/4/4", initial.stateText())
        val restarted = MenuRuntime()
        restarted.definition()
        val updated = assertIs<MenuResult.Updated>(restarted.handle(initial.componentIds, initial.customIds.single(), testMenuContext())).message
        assertEquals(listOf(5, 6, 7, 8), observed)
        assertEquals("8/8/8/8", updated.stateText())
        assertEquals(1, initializations)
    }

    @Test
    fun `inferred suppliers and initialize assignments run only during creation across restart`() = runTest {
        var initializationCalls = 0
        var supplierCalls = 0
        fun MenuRuntime.definition() = registerMessageMenu<Int>("initialize-state") {
            var count by state {
                supplierCalls++
                0
            }
            initialize {
                initializationCalls++
                count = input
            }
            val increment = action("increment") { count++ }
            text("$count")
            actionRow { button(increment, "Increment") }
        }

        val runtime = MenuRuntime()
        val initial = runtime.create(runtime.definition(), 7, testMenuContext())
        assertEquals("7", initial.stateText())
        assertEquals(1, initializationCalls)

        val restarted = MenuRuntime()
        restarted.definition()
        val updated = assertIs<MenuResult.Updated>(
            restarted.handle(initial.componentIds, initial.customIds.single(), testMenuContext()),
        ).message
        assertEquals("8", updated.stateText())
        assertEquals(1, initializationCalls)
        assertEquals(1, supplierCalls)
    }
}
