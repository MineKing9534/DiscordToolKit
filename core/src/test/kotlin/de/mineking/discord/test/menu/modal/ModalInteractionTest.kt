package de.mineking.discord.test.menu.modal

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.optionalTextInput
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.menu.runtime.MenuExecutionException
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.CacheKey
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.menu.modalEvent
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.modals.Modal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class ModalInteractionTest {

    private data class ModalAndErrorInput(val target: Int, val unused: Any = Any())

    @Test
    fun `empty optional input reaches nullable action`() = runTest {
        val submitted = mutableListOf<String?>()
        val runtime = MenuRuntime()
        val form = runtime.registerModalMenu("nullable-input") {
            title("Form")
            val value = modalValue<String?>("value", default = "default")
            label("Value") { optionalTextInput(value.bind()) }
            onSubmit { submitted += value.value() }
        }
        val rendered = runtime.create(form, testMenuContext())
        val id = rendered.componentTree.findAll(ICustomId::class.java).single().customId!!
        runtime.handleModal(rendered.id, testMenuContext(rendered.modalEvent(mapOf(id to ""))))
        assertEquals(listOf<String?>(null), submitted)
    }

    @Test
    fun `empty required input fails before invoking action or submit handler`() = runTest {
        var invoked = false
        val runtime = MenuRuntime()
        val form = runtime.registerModalMenu("required-input") {
            title("Form")
            val input = action<ModalInteractionEvent, String>("input") { invoked = true }
            label("Value") { textInput(input) }
            onSubmit { invoked = true }
        }
        val rendered = runtime.create(form, testMenuContext())
        val id = rendered.componentTree.findAll(ICustomId::class.java).single().customId!!
        val error = assertFailsWith<MenuExecutionException> {
            runtime.handleModal(rendered.id, testMenuContext(rendered.modalEvent(mapOf(id to ""))))
        }
        assertIs<InvalidMenuState>(error.cause)
        assertEquals(false, invoked)
    }

    @Test
    fun `complete modal payload accepts an omitted middle empty carrier`() = runTest {
        val submitted = mutableListOf<String>()
        val runtime = MenuRuntime()
        val form = runtime.registerModalMenu("partial") {
            title("Form")
            val values = List(3) { modalValue<String>("value$it") }
            values.forEachIndexed { index, value -> label("Field $index") { textInput(value.bind()) } }
            onSubmit { submitted += listOf(values[0].value(), values[2].value()) }
        }
        val rendered = runtime.create(form, testMenuContext())
        val ids = rendered.componentTree.findAll(ICustomId::class.java).map { checkNotNull(it.customId) }
        assertTrue(ids.all { it.startsWith('.') })
        val event = rendered.modalEvent(linkedMapOf(ids[0] to "First", ids[2] to "Third"))

        assertEquals(MenuResult.Unchanged, runtime.handleModal(rendered.id, testMenuContext(event)))
        assertEquals(listOf("First", "Third"), submitted)
    }

    @Test
    fun `standalone modal input and state survive restart without a host message`() = runTest {
        val submitted = mutableListOf<String>()
        var initializations = 0
        fun MenuRuntime.definition() = registerModalMenu<ModalAndErrorInput>("rename") {
            val target by state(
                "target",
                fromInput {
                    initializations++
                    input.target
                },
            )
            title("Rename")
            val name = modalValue<String>("name")
            label("Name") { textInput(action = name.bind(), maxLength = 30) }
            onSubmit { submitted += "$target:${name.value()}" }
        }
        val runtime = MenuRuntime()
        val first = runtime.definition()
        val rendered = runtime.create(first, ModalAndErrorInput(42, ByteArray(10_000)), testMenuContext())
        assertTrue(rendered.id.length <= 100)
        assertEquals("Rename", rendered.title)
        val nameId = rendered.componentTree.findAll(ICustomId::class.java).single().customId!!
        val restarted = MenuRuntime()
        restarted.definition()
        assertEquals(
            MenuResult.Unchanged,
            restarted.handleModal(rendered.id, testMenuContext(rendered.modalEvent(mapOf(nameId to "New name")))),
        )
        assertEquals(listOf("42:New name"), submitted)
        assertEquals(1, initializations)
    }

    @Test
    fun `all handlers run in declaration order after complete reconstruction and cleanup`() = runTest {
        val events = mutableListOf<String>()
        var fetches = 0
        val runtime = MenuRuntime()
        val dataKey = CacheKey<String>()
        val form = runtime.registerModalMenu("pipeline") {
            var count by state("count", 0)
            title("Pipeline")
            cache(dataKey) {
                fetches++
                "loaded"
            }
            val first = modalValue<String>("first")
            label("First") { textInput(action = first.bind()) }
            try {
                onSubmit {
                    count++
                    val data = cache[dataKey]
                    events += "first:${first.value()}:$count:$data"
                }
                if (phase == MenuPhase.Handle) events += "after-first"
                val second = modalValue<String>("second")
                label("Second") { textInput(action = second.bind()) }
                onSubmit {
                    val data = cache[dataKey]
                    events += "second:${second.value()}:$count:$data"
                }
            } finally {
                if (phase == MenuPhase.Handle) {
                    delay(1.milliseconds)
                    events += "cleanup"
                }
            }
        }
        val rendered = runtime.create(form, testMenuContext())
        val ids = rendered.componentTree.findAll(ICustomId::class.java).map { it.customId!! }
        val context = testMenuContext(rendered.modalEvent(mapOf(ids[0] to "A", ids[1] to "B")))
        assertEquals(MenuResult.Unchanged, runtime.handleModal(rendered.id, context))
        assertEquals(listOf("after-first", "cleanup", "first:A:1:loaded", "second:B:1:loaded"), events)
        assertEquals(2, fetches)
    }

    @Test
    fun `all field decoding finishes before any assignment or submission callback`() = runTest {
        var calls = 0
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("eager-input-validation") {
            title("Form")
            val first = action<ModalInteractionEvent, String>("first") { calls++ }
            val choices = modalValue<List<String>>()
            renderOnly {
                label("First") { textInput(first) }
                label("Choices") { stringSelect(choices.bind()) { option("one", "One") } }
            }
            onSubmit { calls++ }
        }
        val frame = runtime.create(menu, testMenuContext())
        val ids = frame.modalValueInputIds()
        val failure = assertFailsWith<MenuExecutionException> {
            runtime.handleModal(frame.id, testMenuContext(frame.modalEvent(mapOf(ids[0] to "Alice", ids[1] to "wrong native input type"))))
        }
        assertIs<IllegalStateException>(failure.cause)
        assertEquals(0, calls)
    }

    @Test
    fun `field actions compose captured and mapped input before submission handlers`() = runTest {
        var pair: Pair<Int, String>? = null
        var number = 0
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("composed-fields") {
            title("Form")
            val destination = modalValue<Int>()
            val numeric = destination.bind().map<String> { it.toInt() }
            val parent = action<ModalInteractionEvent, Pair<Int, String>>("capture") { pair = it }
            val captured = parent.bindPartial(7) { key: Int, text: String -> key to text }
            renderOnly {
                label("Text") { textInput(captured) }
                label("Number") { textInput(numeric) }
            }
            onSubmit {
                assertEquals(7 to "hello", pair)
                assertTrue(destination.isPresent())
                number = destination.value()
            }
        }
        val frame = runtime.create(menu, testMenuContext())
        val ids = frame.modalValueInputIds()
        runtime.handleModal(frame.id, testMenuContext(frame.modalEvent(mapOf(ids[0] to "hello", ids[1] to "42"))))
        assertEquals(42, number)
    }

    private fun Modal.modalValueInputIds(): List<String> = componentTree.findAll(ICustomId::class.java).mapNotNull { it.customId }
}
