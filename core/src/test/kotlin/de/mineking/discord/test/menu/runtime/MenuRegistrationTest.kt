package de.mineking.discord.test.menu.runtime

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MenuRegistrationTest {
    @Test
    fun `duplicate IDs across both menu kinds fail without replacing the original`() = runTest {
        val runtime = MenuRuntime()
        val message = runtime.registerMessageMenu("shared") {
            text("Original")
            actionRow { button(Action.None, "Ready") }
        }
        assertFailsWith<IllegalArgumentException> { runtime.registerMessageMenu("shared") {} }
        assertFailsWith<IllegalArgumentException> { runtime.registerModalMenu("shared") {} }
        val modal = runtime.registerModalMenu("form") {
            title("Original form")
            text("Form")
        }
        assertFailsWith<IllegalArgumentException> { runtime.registerMessageMenu("form") {} }
        assertFailsWith<IllegalArgumentException> { runtime.registerModalMenu("form") {} }
        assertEquals(
            "Original",
            MessageComponentTree.of(runtime.create(message, testMenuContext()).components).findAll(TextDisplay::class.java).single().content,
        )
        val renderedModal = runtime.create(modal, testMenuContext())
        assertEquals(MenuResult.Unchanged, runtime.handleModal(renderedModal.id, testMenuContext()))
    }

    @Test
    fun `matching IDs in different runtimes do not transfer menu ownership`() = runTest {
        val owner = MenuRuntime()
        val other = MenuRuntime()
        val message = owner.registerMessageMenu("message") {}
        val modal = owner.registerModalMenu("modal") {}
        other.registerMessageMenu("message") {}
        other.registerModalMenu("modal") {}
        assertFailsWith<IllegalStateException> { other.create(message, testMenuContext()) }
        assertFailsWith<IllegalStateException> { other.create(modal, testMenuContext()) }
    }
}
