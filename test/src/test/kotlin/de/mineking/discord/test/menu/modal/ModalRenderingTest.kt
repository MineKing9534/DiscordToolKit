package de.mineking.discord.test.menu.modal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentTransformationMode
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.components.userSelect
import de.mineking.discord.menu.components.withComponentTransformer
import de.mineking.discord.menu.modal.components.checkboxGroup
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.radioGroup
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.runtime.MenuExecutionException
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.menu.fieldIds
import de.mineking.discord.test.menu.modalEvent
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroup
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroupOption
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.radiogroup.RadioGroup
import net.dv8tion.jda.api.components.radiogroup.RadioGroupOption
import net.dv8tion.jda.api.components.selections.EntitySelectMenu
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.entities.User
import net.dv8tion.jda.api.interactions.modals.ModalMapping
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.utils.data.DataObject
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class GroupOptionsTest {
    @Test
    fun `group builders preserve ordered metadata native options and typed submissions across suspension`() = runTest {
        val existingCheckbox = CheckboxGroupOption.of("Other", "other", "Existing checkbox")
        val existingRadio = RadioGroupOption.of("Other", "other", "Existing radio")
        var checkboxRuns = 0
        var radioRuns = 0
        var submitted: Pair<List<String>, String>? = null
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("group-options") {
            title("Options")
            val checks = modalValue<List<String>>()
            val radio = modalValue<String>()
            label("Checkboxes") {
                checkboxGroup(action = checks.bind(), range = 0..2, required = false) {
                    delay(1.milliseconds)
                    checkboxRuns++
                    option("First", "First", description = "First checkbox", default = true)
                    option(existingRadio)
                }
            }
            label("Radio") {
                radioGroup(action = radio.bind()) {
                    delay(1.milliseconds)
                    radioRuns++
                    option("First", "First", description = "First radio", default = true)
                    option(existingCheckbox)
                }
            }
            onSubmit { submitted = checks.value() to radio.value() }
        }
        val frame = runtime.create(menu, testMenuContext())
        val checks = frame.componentTree.findAll(CheckboxGroup::class.java).single()
        val radio = frame.componentTree.findAll(RadioGroup::class.java).single()
        assertEquals(0, checks.minValues)
        assertEquals(2, checks.maxValues)
        assertFalse(checks.isRequired)
        assertTrue(radio.isRequired)
        assertEquals(listOf("First", "other"), checks.options.map { it.value })
        assertEquals(listOf("First", "other"), radio.options.map { it.value })
        assertEquals("First checkbox", checks.options.first().description)
        assertEquals("First radio", radio.options.first().description)
        assertTrue(checks.options.first().isDefault)
        assertTrue(radio.options.first().isDefault)
        assertEquals("other", checks.options.last().value)
        assertEquals("Existing radio", checks.options.last().description)
        assertEquals("other", radio.options.last().value)
        assertEquals("Existing checkbox", radio.options.last().description)
        assertEquals(1, checkboxRuns)
        assertEquals(1, radioRuns)
        val ids = frame.componentTree.findAll(ICustomId::class.java).mapNotNull { it.customId }
        val fields = listOf(
            ModalMapping(
                null,
                DataObject.empty(),
                groupOptionsData(ids[0], Component.Type.CHECKBOX_GROUP).put("values", listOf("other")),
            ),
            ModalMapping(null, DataObject.empty(), groupOptionsData(ids[1], Component.Type.RADIO_GROUP).put("value", "First")),
        )
        runtime.handleModal(frame.id, testMenuContext(frame.modalEvent(emptyMap(), fields = fields)))
        assertEquals(listOf("other") to "First", submitted)
        // Native options are encoded at render time rather than rebuilt during submission.
        assertEquals(1, checkboxRuns)
        assertEquals(1, radioRuns)
    }

    private fun groupOptionsData(key: String, type: Component.Type): DataObject =
        DataObject.empty().put("id", 0).put("custom_id", key).put("type", type.key)
}

class ModalFragmentationTest {
    private fun modalFragmentationPayload(size: Int): String {
        val random = Random(42)
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        return buildString { repeat(size * 3) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    private fun Modal.modalFragmentationInputIds() = componentTree.findAll(ICustomId::class.java).mapNotNull { it.customId }

    @Test
    fun `modal snapshots use input IDs and restore after restart with shuffled fields`() = runTest {
        val stored = modalFragmentationPayload(120)
        var received: List<String>? = null
        fun MenuRuntime.form() = registerModalMenu("fragmented") {
            title("Form")
            val data by state("data", stored)
            val first = modalValue<String> { label("First") { textInput(it.bind()) } }
            val second = modalValue<String> { label("Second") { textInput(it.bind()) } }
            onSubmit { received = listOf(data, first.value(), second.value()) }
        }
        val firstRuntime = MenuRuntime()
        val frame = firstRuntime.create(firstRuntime.form(), testMenuContext())
        val ids = frame.modalFragmentationInputIds()
        assertTrue(frame.id.startsWith("dm."))
        assertEquals(100, frame.id.length)
        assertTrue((ids + frame.id).all { it.length <= 100 })
        val restored = MenuRuntime().also { it.form() }
        assertEquals(Defer.Reply(false), restored.deferral(frame.id, frame.fieldIds().reversed()))

        restored.handleModal(frame.id, testMenuContext(frame.modalEvent(linkedMapOf(ids[1] to "Two", ids[0] to "One"))))

        assertEquals(listOf(stored, "One", "Two"), received)
    }
}

class ModalInputTest {
    @Test
    fun `disabled scopes leave modal select fields enabled`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("modal-disabled") {
            title("Form")
            val users = modalValue<List<User>>()
            disabledIf(true) {
                label("Users") { userSelect(users.bind()) }
            }
        }
        val modal = runtime.create(menu, testMenuContext())
        assertFalse(modal.componentTree.findAll(EntitySelectMenu::class.java).single().isDisabled)
    }

    @Test
    fun `DSL label inputs transform before labels without losing following transformation scopes`() = runTest {
        val visited = mutableListOf<Component>()
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("label-transform") {
            title("Form")
            val value = modalValue<String>()
            withComponentTransformer({ component ->
                visited += component
                component
            }, ComponentTransformationMode.Replace) {
                label("Input") { textInput(value.bind()) }
                text("Following")
            }
        }

        val modal = runtime.create(menu, testMenuContext())
        assertEquals(3, visited.size)
        assertIs<TextInput>(visited[0])
        assertIs<Label>(visited[1])
        assertIs<TextDisplay>(visited[2])
        assertEquals(1, modal.componentTree.findAll(TextInput::class.java).size)
    }

    @Test
    fun `raw modal inputs are rejected during registration including native subtrees`() = runTest {
        for (nativeLabel in listOf(false, true)) {
            var registrationCompleted = false
            val runtime = MenuRuntime()
            val menu = runtime.registerModalMenu("raw-input") {
                title("Form")
                val input = TextInput.create("raw", TextInputStyle.SHORT).build()
                if (nativeLabel) {
                    component(Label.of("Raw", input))
                } else {
                    label("Raw") { component(input) }
                }
                registrationCompleted = true
            }

            val error = assertFailsWith<MenuExecutionException> { runtime.create(menu, testMenuContext()) }
            assertEquals("Interactive components must be bound to an action", assertIs<IllegalArgumentException>(error.cause).message)
            assertFalse(registrationCompleted)
        }
    }

    @Test
    fun `numeric field IDs preserve optional and required entity selects`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("entity-required") {
            title("Form")
            val optional = modalValue<List<User>>("optional")
            val required = modalValue<List<User>>("required")
            text("Entity selections")
            label("Optional") { userSelect(optional.bind(), required = false) }
            label("Required") { userSelect(required.bind(), required = true) }
        }
        repeat(2) { _ ->
            val fields = runtime.create(menu, testMenuContext()).componentTree.findAll(EntitySelectMenu::class.java)
            assertEquals(listOf(false, true), fields.map { it.isRequired })
            assertTrue(fields.all { it.uniqueId > 0 })
            // Neither the static text nor the enclosing labels consume field positions.
            assertEquals(listOf(1, 2), fields.map { it.uniqueId and 0x3F })
        }
    }
}
