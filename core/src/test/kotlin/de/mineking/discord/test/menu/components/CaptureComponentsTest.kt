package de.mineking.discord.test.menu.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.captureComponents
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CaptureComponentsTest {
    @Test
    fun `callback captured during handling cannot insert during rendering of the same transaction`() = runTest {
        val runtime = MenuRuntime()
        var retained: (() -> Unit)? = null
        var rejected = 0
        val menu = runtime.registerMessageMenu("lazy-cross-body") {
            if (phase == MenuPhase.Handle) {
                val (_, insert) = captureComponents { text("Stale") }
                retained = { insert() }
            } else {
                retained?.let { insert ->
                    val error = assertFailsWith<IllegalStateException> { insert() }
                    assertEquals(
                        "Deferred components must be applied in the declaration body where they were declared",
                        error.message,
                    )
                    rejected++
                }
            }
            val refresh = action("refresh") { rerender() }
            actionRow { button(refresh, "Refresh") }
        }
        val message = runtime.create(menu, testMenuContext())
        assertEquals(0, rejected)
        assertIs<MenuResult.Updated>(runtime.handle(message.componentIds, message.customIds.single(), testMenuContext()))
        assertEquals(1, rejected)
    }

    @Test
    fun `result is available before insertion and declarations reconstruct during handling`() = runTest {
        val runtime = MenuRuntime()
        var definitions = 0
        val menu = runtime.registerMessageMenu("lazy-action") {
            var count by state("count", 0)
            val (increment, insert) = captureComponents {
                definitions++
                delay(1)
                val increment = action("increment") { count++ }
                actionRow { button(increment, "Increment") }
                increment
            }
            text("Before: $count")
            // The action returned by the definition is usable before its components are inserted.
            actionRow { button(increment, "Other") }
            insert()
            text("After")
        }
        val initial = runtime.create(menu, testMenuContext())
        assertEquals(1, definitions)
        val tree = MessageComponentTree.of(initial.components)
        assertEquals(listOf("Other", "Increment"), tree.findAll(Button::class.java).map { it.label })
        assertIs<TextDisplay>(initial.components.first())
        assertIs<TextDisplay>(initial.components.last())
        val id = checkNotNull(tree.findAll(Button::class.java).last().customId)
        val updated = assertIs<MenuResult.Updated>(runtime.handle(initial.componentIds, id, testMenuContext())).message
        assertTrue(definitions > 1)
        assertEquals("Before: 1", MessageComponentTree.of(updated.components).findAll(TextDisplay::class.java).first().content)
    }

    @Test
    fun `components can be inserted in another compatible scope with declaration context`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("lazy-placement") {
            val (_, insert) = actionRow {
                button(Action.None, "First")
                disabledIf(true) {
                    captureComponents {
                        button(Action.None, "Captured")
                        42
                    }
                }
            }
            actionRow {
                button(Action.None, "Second")
                insert()
            }
        }
        val message = runtime.create(menu, testMenuContext())
        val buttons = MessageComponentTree.of(message.components).findAll(Button::class.java)
        assertEquals(listOf("First", "Second", "Captured"), buttons.map { it.label })
        assertTrue(buttons.last().isDisabled)
    }

    @Test
    fun `unused and failed definitions do not insert nodes and nested capture restores its sink`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("lazy-capture") {
            val (value, _) = captureComponents {
                text("Unused")
                42
            }
            assertEquals(42, value)
            assertFailsWith<IllegalArgumentException> {
                captureComponents {
                    text("Failed")
                    throw IllegalArgumentException("failure")
                }
            }
            val (_, insert) = captureComponents {
                text("Outer before")
                val (_, inner) = captureComponents { text("Inner") }
                text("Outer after")
                inner()
            }
            text("First")
            insert()
            assertFailsWith<IllegalStateException> { insert() }
            text("Last")
        }
        val message = runtime.create(menu, testMenuContext())
        assertEquals(
            listOf("First", "Outer before", "Outer after", "Inner", "Last"),
            MessageComponentTree.of(message.components).findAll(TextDisplay::class.java).map { it.content },
        )
    }
}
