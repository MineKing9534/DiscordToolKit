package de.mineking.discord.test.menu

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.ContextKey
import de.mineking.discord.menu.components.provideContext
import de.mineking.discord.menu.components.provides
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.components.value
import de.mineking.discord.menu.key
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.menuButton
import de.mineking.discord.menu.message.components.modalButton
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.menu.submenu
import de.mineking.discord.menu.submodal
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MenuNavigationTest {
    private fun RenderedMessage.componentNavigationTexts() = MessageComponentTree.of(components)
        .findAll(TextDisplay::class.java).map { it.content }
    private fun RenderedMessage.componentNavigationButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!

    @Test
    fun `reusable message components declare isolated submenus with inherited state and context`() = runTest {
        val caption = ContextKey("default")
        suspend fun MessageComponentScope<ActionRow>.counter(label: String) {
            var count by state("count", 2)
            val child = submenu("details") {
                var local by state("local", 10)
                val increment = action("increment") {
                    count++
                    local++
                }
                text("${caption.value}:$count:$local")
                actionRow { button(increment, "Increment") }
            }
            val open = action("open") { replyMenu(child) }
            actionRow { button(open, label) }
        }
        fun MenuRuntime.definition() = registerMessageMenu("widgets") {
            container {
                key("left") { provideContext(caption provides "Left") { counter("Left") } }
                key("right") { provideContext(caption provides "Right") { counter("Right") } }
            }
        }
        val originalRuntime = MenuRuntime()
        val first = originalRuntime.definition()
        val original = originalRuntime.create(first, testMenuContext())
        val left = assertIs<MenuResult.ReplyMenu>(
            originalRuntime.handle(original.componentIds, original.componentNavigationButtonId("Left"), testMenuContext()),
        ).message
        assertEquals(listOf("Left:2:10"), left.componentNavigationTexts())
        val restarted = MenuRuntime()
        restarted.definition()
        val updated = assertIs<MenuResult.Updated>(
            restarted.handle(left.componentIds, left.componentNavigationButtonId("Increment"), testMenuContext()),
        ).message
        assertEquals(listOf("Left:3:11"), updated.componentNavigationTexts())
        val right = assertIs<MenuResult.ReplyMenu>(
            restarted.handle(original.componentIds, original.componentNavigationButtonId("Right"), testMenuContext()),
        ).message
        assertEquals(listOf("Right:2:10"), right.componentNavigationTexts())
    }

    private val context = testMenuContext().copy(messageId = 123)
    private fun RenderedMessage.nestedMenuTexts() = MessageComponentTree.of(
        components,
    ).findAll(TextDisplay::class.java).map { it.content }
    private suspend fun MenuRuntime.nestedMenuClick(message: RenderedMessage, index: Int = 0) =
        handle(message.componentIds, message.customIds[index], context)

    @Test
    fun `menu buttons navigate nested menus and restore parents after restart`() = runTest {
        fun MenuRuntime.definition() = registerMessageMenu("buttons") {
            text("Root")
            actionRow {
                menuButton("edit", "Edit", defer = Defer.Edit, initial = { 42 }) { back ->
                    val value by state("value", fromInput { input })
                    text("Edit:$value")
                    actionRow {
                        menuButton("details", "Details", defer = Defer.Edit) { parent ->
                            text("Details:$value")
                            actionRow { button(parent, "Back") }
                        }
                        button(back, "Back")
                    }
                }
            }
        }
        val first = MenuRuntime()
        val root = first.create(first.definition(), testMenuContext())
        assertEquals(listOf(1), root.componentIds.map { it.uniqueId and 0x3F })
        val edit = assertIs<MenuResult.ReplyMenu>(first.nestedMenuClick(root)).message
        assertEquals(listOf("Edit:42"), edit.nestedMenuTexts())
        // Reconstructing ancestors must not carry their registration counters into the child pass.
        assertEquals(listOf(1, 2), edit.componentIds.map { it.uniqueId and 0x3F })

        val restarted = MenuRuntime()
        restarted.definition()
        val details = assertIs<MenuResult.ReplyMenu>(restarted.nestedMenuClick(edit)).message
        assertEquals(listOf("Details:42"), details.nestedMenuTexts())
        assertEquals(listOf(1), details.componentIds.map { it.uniqueId and 0x3F })
        val restoredEdit = assertIs<MenuResult.ReplyMenu>(restarted.nestedMenuClick(details)).message
        assertEquals(listOf("Edit:42"), restoredEdit.nestedMenuTexts())
        assertEquals(edit.componentIds.map { it.uniqueId }, restoredEdit.componentIds.map { it.uniqueId })
        val restoredRoot = assertIs<MenuResult.ReplyMenu>(restarted.nestedMenuClick(restoredEdit, 1)).message
        assertEquals(listOf("Root"), restoredRoot.nestedMenuTexts())
        assertEquals(root.componentIds.map { it.uniqueId }, restoredRoot.componentIds.map { it.uniqueId })
    }

    @Test
    fun `message submenus can nest further and end in a submodal`() = runTest {
        var received = 0
        fun MenuRuntime.definition() = registerMessageMenu("wizard") {
            val value by state("value", 7)
            val child = submenu("page") {
                val doubled = value * 2
                val form = submodal("confirm") {
                    title("Confirm")
                    onSubmit { received = doubled }
                    text("Form")
                }
                val open = action<ButtonInteractionEvent, Unit>("confirm", defer = Defer.None) { replyModal(form) }
                actionRow { button(open, "Confirm") }
            }
            val open = action<ButtonInteractionEvent, Unit>("open") { replyMenu(child) }
            actionRow { button(open, "Open") }
        }
        val first = MenuRuntime()
        val root = first.definition()
        val page = assertIs<MenuResult.ReplyMenu>(first.nestedMenuClick(first.create(root, testMenuContext()))).message
        val form = assertIs<MenuResult.ReplyModal>(first.nestedMenuClick(page)).modal
        val restarted = MenuRuntime()
        restarted.definition()
        restarted.handleModal(form.id, testMenuContext())
        assertEquals(14, received)
    }
}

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
