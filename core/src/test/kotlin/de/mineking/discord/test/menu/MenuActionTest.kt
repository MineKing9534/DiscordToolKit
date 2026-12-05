package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.plus
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

class MenuActionTest {
    private fun RenderedMessage.actionButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!

    @Test
    fun `restart dispatch uses the rendered argument even when current list data differs`() = runTest {
        var offered = listOf(42, 73)
        val received = mutableListOf<Int>()
        var renders = 0
        fun MenuRuntime.definition() = registerMessageMenu("restart-args") {
            val choose = action<ButtonInteractionEvent, Int>("choose") { id ->
                delay(1.milliseconds)
                received += id
            }
            renderOnly {
                renders++
                actionRow { offered.forEach { id -> button(choose.bind(id), "$id") } }
            }
        }
        val runtime = MenuRuntime()
        val first = runtime.definition()
        val initial = runtime.create(first, testMenuContext())
        offered = listOf(99)
        val restarted = MenuRuntime()
        restarted.definition()
        assertEquals(MenuResult.Unchanged, restarted.handle(initial.componentIds, initial.actionButtonId("42"), testMenuContext()))
        assertEquals(listOf(42), received)
        assertEquals(1, renders)
    }

    @Test
    fun `chained partial captures survive restart and combine in reverse order`() = runTest {
        val received = mutableListOf<Triple<Int, Long, List<String>>>()
        var group = 42
        var owner = 7L
        fun MenuRuntime.definition() = registerMessageMenu("partial-chain") {
            val choose = action<Triple<Int, Long, List<String>>>("choose") { received += it }
            val grouped = choose.bindPartial(group) { id: Int, rest: Pair<Long, List<String>> ->
                Triple(id, rest.first, rest.second)
            }
            val owned = grouped.bindPartial(owner) { id: Long, values: List<String> -> id to values }
            val copied = owned.map<List<String>> { it.toList() }
            renderOnly { actionRow { stringSelect(copied) { option("one", "One") } } }
        }
        val first = MenuRuntime()
        val frame = first.create(first.definition(), testMenuContext())
        group = 99
        owner = 88L
        val restarted = MenuRuntime()
        restarted.definition()
        restarted.handle(frame.componentIds, frame.customIds.single(), testMenuContext(stringSelectEvent(listOf("one"))))
        assertEquals(listOf(Triple(42, 7L, listOf("one"))), received)
    }

    @Test
    fun `plus combines compatible inputs and ignores Unit inputs`() = runTest {
        val calls = mutableListOf<String>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("combined-actions") {
            val number = action<Number>("number") { calls += "number:$it" }
            val integer = action<Int>("integer") { calls += "integer:$it" }
            val unitLeft = action("unit-left") { calls += "unit-left" }
            val unitRight = action("unit-right") { calls += "unit-right" }

            val compatible: Action<GenericInteractionCreateEvent, Int> = number + integer
            val leftUnit: Action<GenericInteractionCreateEvent, Int> = unitLeft + integer
            val rightUnit: Action<GenericInteractionCreateEvent, Int> = integer + unitRight
            val bothUnit: Action<GenericInteractionCreateEvent, Unit> = unitLeft + unitRight

            actionRow {
                button(compatible.bind(1), "Compatible")
                button(leftUnit.bind(2), "Unit left")
                button(rightUnit.bind(3), "Unit right")
                button(bothUnit, "Both Unit")
            }
        }
        val frame = runtime.create(menu, testMenuContext())
        for (customId in frame.customIds) {
            runtime.handle(frame.componentIds, customId, testMenuContext(buttonEvent()))
        }
        assertEquals(
            listOf(
                "number:1",
                "integer:1",
                "unit-left",
                "integer:2",
                "integer:3",
                "unit-right",
                "unit-left",
                "unit-right",
            ),
            calls,
        )
    }
}
