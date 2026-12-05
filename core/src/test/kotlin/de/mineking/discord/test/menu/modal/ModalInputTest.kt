package de.mineking.discord.test.menu.modal

import de.mineking.discord.menu.components.ComponentTransformationMode
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.components.userSelect
import de.mineking.discord.menu.components.withComponentTransformer
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.runtime.MenuExecutionException
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.selections.EntitySelectMenu
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.entities.User
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ModalInputTest {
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
    fun `numeric field IDs preserve requiredness and disabled scopes leave modal selects enabled`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("entity-required") {
            title("Form")
            val optional = modalValue<List<User>>("optional")
            val required = modalValue<List<User>>("required")
            text("Entity selections")
            disabledIf(true) {
                label("Optional") { userSelect(optional.bind(), required = false) }
                label("Required") { userSelect(required.bind(), required = true) }
            }
        }
        repeat(2) { _ ->
            val fields = runtime.create(menu, testMenuContext()).componentTree.findAll(EntitySelectMenu::class.java)
            assertEquals(listOf(false, true), fields.map { it.isRequired })
            assertTrue(fields.none { it.isDisabled })
            assertTrue(fields.all { it.uniqueId > 0 })
            // Neither the static text nor the enclosing labels consume field positions.
            assertEquals(listOf(1, 2), fields.map { it.uniqueId and 0x3F })
        }
    }
}
