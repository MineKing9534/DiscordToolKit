package de.mineking.discord.test.menu

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.modalButton
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MenuParentNavigationTest {
    private val source = testMenuContext().copy(messageId = 123)
    private fun RenderedMessage.parentNavigationTexts() = MessageComponentTree.of(components)
        .findAll(TextDisplay::class.java).map { it.content }
    private fun RenderedMessage.parentNavigationButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!
    private suspend fun MenuRuntime.parentNavigationClick(message: RenderedMessage, label: String) =
        handle(message.componentIds, message.parentNavigationButtonId(label), source)

    @Test
    fun `modal buttons resume complete parent state after restart without leaking modal local values`() = runTest {
        var initializations = 0
        val modalValues = mutableListOf<Int>()
        fun MenuRuntime.definition() = registerMessageMenu<Int>("owner") {
            var count by state("count", 1)
            actionRow {
                modalButton("edit", "Edit") {
                    var temporary by state("temporary", 100)
                    title("Edit")
                    text("Form")
                    onSubmit {
                        assertFalse(hasReply)
                        count++
                        temporary++
                    }
                    onSubmit {
                        assertFalse(hasReply)
                        modalValues += temporary
                    }
                }
            }
            var later by state(
                "later",
                fromInput {
                    initializations++
                    input
                },
            )
            val increment = action("later") { later++ }
            text("$count:$later")
            actionRow { button(increment, "Later") }
        }
        val runtime = MenuRuntime()
        val first = runtime.definition()
        val original = runtime.create(first, 7, testMenuContext())
        val changed = assertIs<MenuResult.Updated>(runtime.parentNavigationClick(original, "Later")).message
        val modal = assertIs<MenuResult.ReplyModal>(runtime.parentNavigationClick(changed, "Edit")).modal
        val restarted = MenuRuntime()
        restarted.definition()
        val reply = assertIs<MenuResult.ReplyMenu>(restarted.handleModal(modal.id, source))
        assertTrue(reply.replace)
        assertNull(reply.updateOriginal)
        assertEquals(listOf("2:8"), reply.message.parentNavigationTexts())
        val again = assertIs<MenuResult.ReplyModal>(restarted.parentNavigationClick(reply.message, "Edit")).modal
        val returned = assertIs<MenuResult.ReplyMenu>(restarted.handleModal(again.id, source)).message
        assertEquals(listOf("3:8"), returned.parentNavigationTexts())
        assertEquals(listOf(101, 101), modalValues)
        assertEquals(1, initializations)
    }
}
