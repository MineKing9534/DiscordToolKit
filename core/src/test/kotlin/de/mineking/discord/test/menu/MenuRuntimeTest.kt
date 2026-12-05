package de.mineking.discord.test.menu

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class MenuRuntimeTest {
    private fun RenderedMessage.menuRuntimeTexts() = MessageComponentTree.of(components)
        .findAll(TextDisplay::class.java).map { it.content }
    private fun RenderedMessage.menuRuntimeButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!

    @Test
    fun `state restores in a completely new runtime without the original input`() = runTest {
        class Input(val start: Int, val unused: Any)
        var initializations = 0
        fun MenuRuntime.definition() = registerMessageMenu<Input>("counter") {
            var count by state(
                "count",
                fromInput {
                    initializations++
                    input.start
                },
            )
            val increment = action<ButtonInteractionEvent, Unit>("increment") { count++ }
            renderOnly {
                text("Count: $count")
                actionRow { button(increment, "+") }
            }
        }
        val runtime = MenuRuntime()
        val first = runtime.definition()
        val initial = runtime.create(first, Input(4, ByteArray(100_000)), testMenuContext())
        val restored = MenuRuntime()
        restored.definition()
        val result = assertIs<MenuResult.Updated>(restored.handle(initial.componentIds, initial.menuRuntimeButtonId("+"), testMenuContext()))
        assertEquals(listOf("Count: 5"), result.message.menuRuntimeTexts())
        assertEquals(1, initializations)
    }

    @Test
    fun `the body runs in two phases but the callback runs once and assignments batch`() = runTest {
        val phases = mutableListOf<MenuPhase>()
        var clicks = 0
        var presentations = 0
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("phases") {
            phases += phase
            var count by state("count", 0)
            val increment = action<ButtonInteractionEvent, Unit>("increment") {
                delay(1.milliseconds)
                clicks++
                count++
                count++
            }
            renderOnly {
                presentations++
                text("$count")
                actionRow { button(increment, "+") }
            }
        }
        val initial = runtime.create(menu, testMenuContext())
        phases.clear()
        presentations = 0
        val updated = assertIs<MenuResult.Updated>(runtime.handle(initial.componentIds, initial.menuRuntimeButtonId("+"), testMenuContext()))
        assertEquals(listOf(MenuPhase.Handle, MenuPhase.Render), phases)
        assertEquals(1, clicks)
        assertEquals(1, presentations)
        assertEquals(listOf("2"), updated.message.menuRuntimeTexts())
    }

    @Test
    fun `cancellation is not wrapped or reported`() = runTest {
        val cancellation = CancellationException("Cancelled")
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val menu = runtime.registerMessageMenu("cancelled") { throw cancellation }
        val failure = assertFailsWith<CancellationException> { runtime.create(menu, testMenuContext()) }
        assertSame(cancellation, failure)
        assertTrue(errors.isEmpty())
    }
}
