package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.key
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.MemoryKey
import de.mineking.discord.menu.state.MemoryScope
import de.mineking.discord.menu.state.MutableState
import de.mineking.discord.menu.state.State
import de.mineking.discord.menu.state.ref
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MenuStateTest {
    private fun RenderedMessage.memoryTexts() =
        MessageComponentTree.of(components).findAll(TextDisplay::class.java).map { it.content }

    @Test
    fun `runtime memory spans menus messages and key paths but never runtimes`() = runTest {
        val cacheKey = MemoryKey<Any>(MemoryScope.Runtime)
        val observed = mutableListOf<Any>()
        var initialized = 0
        fun MenuRuntime.definition(id: String) = registerMessageMenu(id) {
            observed += memory(cacheKey) {
                initialized++
                Any()
            }
            key("nested") {
                observed += memory(cacheKey) {
                    initialized++
                    Any()
                }
            }
            actionRow { button(Action.None, "Value") }
        }
        val runtime = MenuRuntime()
        val first = runtime.definition("first")
        val second = runtime.definition("second")
        runtime.create(first, testMenuContext())
        runtime.create(first, testMenuContext())
        runtime.create(second, testMenuContext())
        observed.forEach { assertSame(observed.first(), it) }
        val separateRuntime = MenuRuntime()
        val separate = separateRuntime.definition("first")
        separateRuntime.create(separate, testMenuContext())
        assertNotSame(observed.first(), observed.last())
        assertEquals(2, initialized)
    }

    @Test
    fun `handlers use their declared key path and memory survives interactions but not a new runtime`() = runTest {
        val counterKey = MemoryKey<AtomicInteger>(MemoryScope.Key)
        var initializations = 0
        fun MenuRuntime.definition() = registerMessageMenu("counter") {
            var count by state("count", 0)
            key("controls") {
                val counter = memory(counterKey) {
                    initializations++
                    AtomicInteger()
                }
                val increment = action("increment") {
                    assertSame(counter, memory(counterKey) { error("Already initialized") })
                    counter.incrementAndGet()
                    count++
                }
                text("$count:${counter.get()}")
                actionRow { button(increment, "Increment") }
            }
        }
        val runtime = MenuRuntime()
        val menu = runtime.definition()
        val first = runtime.create(menu, testMenuContext())
        val second = runtime.create(menu, testMenuContext())
        val updated = assertIs<MenuResult.Updated>(runtime.handle(first.componentIds, first.customIds.single(), testMenuContext())).message
        assertEquals(listOf("1:1"), updated.memoryTexts())
        val other = assertIs<MenuResult.Updated>(runtime.handle(second.componentIds, second.customIds.single(), testMenuContext())).message
        assertEquals(listOf("1:2"), other.memoryTexts())
        assertEquals(listOf("0:2"), runtime.create(menu, testMenuContext()).memoryTexts())
        assertEquals(1, initializations)
        val restarted = MenuRuntime()
        restarted.definition()
        val restored = assertIs<MenuResult.Updated>(
            restarted.handle(updated.componentIds, updated.customIds.single(), testMenuContext()),
        ).message
        assertEquals(listOf("2:1"), restored.memoryTexts())
        assertEquals(2, initializations)
    }

    @Test
    fun `memory is not serialized and changing it does not request a rerender`() = runTest {
        val counterKey = MemoryKey<AtomicInteger>(MemoryScope.Menu)
        val payloadKey = MemoryKey<ByteArray>(MemoryScope.Menu)
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("transient-memory") {
            val counter = memory(counterKey) { AtomicInteger() }
            val payload = memory(payloadKey) { ByteArray(100_000) }
            val increment = action("increment") { counter.incrementAndGet() }
            text("${counter.get()}:${payload.size}")
            actionRow { button(increment, "Increment") }
        }
        val first = runtime.create(menu, testMenuContext())
        assertEquals(MenuResult.Unchanged, runtime.handle(first.componentIds, first.customIds.single(), testMenuContext()))
        val second = runtime.create(menu, testMenuContext())
        assertEquals(listOf("1:100000"), second.memoryTexts())
        assertEquals(first.componentIds, second.componentIds)
        assertTrue(second.customIds.single().length <= 100)
    }
}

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
    fun `initialize assigns previously declared state from input only during creation`() = runTest {
        var initializationCalls = 0
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu<Int>("initialize-state") {
            var count by state("count", 0)
            initialize {
                initializationCalls++
                count = input
            }
            val increment = action("increment") { count++ }
            text("$count")
            actionRow { button(increment, "Increment") }
        }

        val initial = runtime.create(menu, 7, testMenuContext())
        assertEquals("7", initial.stateText())
        assertEquals(1, initializationCalls)

        val updated = assertIs<MenuResult.Updated>(
            runtime.handle(initial.componentIds, initial.customIds.single(), testMenuContext()),
        ).message
        assertEquals("8", updated.stateText())
        assertEquals(1, initializationCalls)
    }

    @Test
    fun `explicit and inferred suppliers and inferred input initialize once across restart`() = runTest {
        var explicitCalls = 0
        var inferredCalls = 0
        var inputCalls = 0
        fun MenuRuntime.definition() = registerMessageMenu<Int>("state-suppliers") {
            val explicit = state("explicit") {
                explicitCalls++
                1
            }
            var inferred by state {
                inferredCalls++
                2
            }
            var initialized by state(
                fromInput {
                    inputCalls++
                    input
                },
            )
            val increment = action("increment") {
                explicit.value++
                inferred++
                initialized++
            }
            text("${explicit.value}/$inferred/$initialized/$inferred")
            actionRow { button(increment, "Increment") }
        }
        val original = MenuRuntime()
        val before = original.definition()
        val initial = original.create(before, 7, testMenuContext())
        assertEquals("1/2/7/2", initial.stateText())
        val runtime = MenuRuntime()
        runtime.definition()
        val updated = assertIs<MenuResult.Updated>(runtime.handle(initial.componentIds, initial.customIds.single(), testMenuContext())).message
        assertEquals("2/3/8/3", updated.stateText())
        assertEquals(1, explicitCalls)
        assertEquals(1, inferredCalls)
        assertEquals(1, inputCalls)
    }

    @Test
    fun `inferred state references and delegated aliases survive a runtime restart`() = runTest {
        var initialized = 0
        fun MenuRuntime.definition() = registerMessageMenu("state-refs") {
            val count by state {
                initialized++
                1
            }
            val reference = count.ref
            assertEquals("count", reference.key.path)
            var alias by count.ref
            val increment = action("increment") {
                yield()
                assertSame(reference, count.ref)
                count.ref.value++
                alias++
            }
            text("$count/$alias")
            actionRow { button(increment, "Increment") }
        }
        val original = MenuRuntime()
        val before = original.definition()
        val initial = original.create(before, testMenuContext())
        val restarted = MenuRuntime()
        restarted.definition()
        val updated = assertIs<MenuResult.Updated>(
            restarted.handle(initial.componentIds, initial.customIds.single(), testMenuContext()),
        ).message
        assertEquals("3/3", updated.stateText())
        assertEquals(1, initialized)
    }
}
