package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.components.userSelect
import de.mineking.discord.menu.globalAction
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.plus
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.User
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class MenuActionTest {
    private fun RenderedMessage.actionButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!

    @Test
    fun `one definition supports different parameters and reusable bound references`() = runTest {
        val received = mutableListOf<Int>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("parameters") {
            val choose = action<ButtonInteractionEvent, Int>("choose") { id -> received += id }
            renderOnly {
                val first = choose.bind(42)
                actionRow {
                    button(first, "First")
                    button(choose.bind(73), "Second")
                    button(first, "Again")
                }
            }
        }
        val initial = runtime.create(menu, testMenuContext())
        assertEquals(3, initial.customIds.distinct().size)
        for (id in initial.customIds) {
            assertEquals(MenuResult.Unchanged, runtime.handle(initial.componentIds, id, testMenuContext()))
        }
        assertEquals(listOf(42, 73, 42), received)
    }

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

class MenuGlobalActionTest {
    private fun RenderedMessage.globalActionButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!

    @Test
    fun `global actions are normal Actions and dispatch from the shared message envelope`() = runTest {
        val errors = mutableListOf<Throwable>()
        var calls = 0
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val action: Action<ButtonInteractionEvent, Unit> = runtime.globalAction<ButtonInteractionEvent>("global-click") { calls++ }
        val menu = runtime.registerMessageMenu("global-owner") {
            actionRow { button(action, "Global") }
        }
        val rendered = runtime.create(menu, MenuContext(interaction = null, jda = buttonEvent().jda))
        val customId = rendered.globalActionButtonId("Global")
        assertTrue(customId.startsWith("dk."))

        val transport = MenuListenerTransport(rendered, componentId = customId)
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        coroutineContext.job.children.toList().joinAll()

        assertEquals(1, calls)
        assertTrue(errors.isEmpty(), errors.toString())
        assertTrue(transport.reads.isEmpty())
        assertEquals(listOf("deferEdit"), transport.calls)
    }

    @Test
    fun `mixed local and global stream survives restart and nonprefixed clicks with large captures`() = runTest {
        val globalBytes = Random(42).nextBytes(150)
        val localBytes = Random(43).nextBytes(60)
        val received = mutableListOf<ByteArray>()
        var declarations = 0
        fun MenuRuntime.definition(): de.mineking.discord.menu.message.MessageMenu<Unit> {
            val global = globalAction<ButtonInteractionEvent, ByteArray>("large-global") { received += it }
            val ping = globalAction<ButtonInteractionEvent>("ping") {}
            return registerMessageMenu("mixed-stream") {
                declarations++
                var count by state("count", 7)
                val local = action<ButtonInteractionEvent, ByteArray>("local") {
                    received += it
                    count++
                }
                text("$count")
                actionRow {
                    button(local.bind(localBytes), "Local")
                    button(global.bind(globalBytes), "Global")
                    button(ping, "Ping")
                    button(Action.None, "None")
                    button(Action.None, "More capacity")
                }
            }
        }
        val first = MenuRuntime()
        val original = first.create(first.definition(), testMenuContext())
        assertEquals(1, original.customIds.count { it.startsWith("dk.") })
        assertEquals(original.customIds.size, original.customIds.distinct().size)
        assertFalse(original.globalActionButtonId("Global").startsWith("dk."))
        assertTrue(original.customIds.all { it.length <= 100 })
        val errors = mutableListOf<Throwable>()
        val restarted = MenuRuntime(errorHandler = { errors += exception })
        restarted.definition()
        val before = declarations
        val transport = MenuListenerTransport(original, componentId = original.globalActionButtonId("Global"))
        MenuListener(restarted, this).onGenericComponentInteractionCreate(transport.componentEvent())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf("deferEdit"), transport.calls)
        assertContentEquals(globalBytes, received.single())
        assertEquals(before, declarations, "Global routing must not reconstruct the local menu")
        assertEquals(Defer.Edit, restarted.deferral(original.componentIds.reversed(), original.globalActionButtonId("Local")))
        assertIs<MenuResult.Updated>(restarted.handle(original.componentIds.reversed(), original.globalActionButtonId("Local"), testMenuContext()))
        assertContentEquals(localBytes, received.last())
        assertEquals(MenuResult.Unchanged, restarted.handle(original.componentIds, original.globalActionButtonId("None"), testMenuContext()))
    }
}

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

@OptIn(ExperimentalCoroutinesApi::class)
class MenuActionConcurrencyTest {
    @Test
    fun `child failure is reported once cancels siblings and does not roll back source`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val errors = mutableListOf<Throwable>()
        var siblingCancelled = false
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val details = runtime.registerMessageMenu("details") {
            gate.await()
            error("Details failed")
        }
        val source = runtime.registerMessageMenu("source") {
            val open = action("open") {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        siblingCancelled = true
                    }
                }
                async { replyMenu(details) }
                rerender()
            }
            actionRow { button(open, "Open") }
        }
        val initial = runtime.create(source, testMenuContext())
        val transport = MenuListenerTransport(initial, componentId = initial.customIds.single())
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        runCurrent()
        assertEquals(1, transport.edits.size)
        gate.complete(Unit)
        coroutineContext.job.children.toList().joinAll()
        assertTrue(siblingCancelled)
        assertEquals("Details failed", errors.single().message)
        assertEquals(1, transport.edits.size)
        assertTrue(transport.replies.isEmpty())
    }

    @Test
    fun `caller cancellation cancels reply preparation and siblings without reporting an error`() = runTest {
        var cleaned = false
        var siblingCancelled = false
        val runtime = MenuRuntime()
        val details = runtime.registerMessageMenu("details") {
            try {
                awaitCancellation()
            } finally {
                cleaned = true
            }
        }
        val source = runtime.registerMessageMenu("source") {
            val open = action("open") {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        siblingCancelled = true
                    }
                }
                async { replyMenu(details) }
            }
            actionRow { button(open, "Open") }
        }
        val initial = runtime.create(source, testMenuContext())
        val handling = launch { runtime.handle(initial.componentIds, initial.customIds.single(), testMenuContext()) }
        runCurrent()
        handling.cancelAndJoin()
        assertTrue(cleaned)
        assertTrue(siblingCancelled)
    }
}
