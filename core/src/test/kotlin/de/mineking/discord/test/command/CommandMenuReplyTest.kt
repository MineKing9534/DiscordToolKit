package de.mineking.discord.test.command

import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.runtime.CommandManager
import de.mineking.discord.command.runtime.SlashCommandScope
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class CommandMenuReplyTest {
    @Test
    fun `menu replies use initial deferred and followup paths with native interaction context`() = runTest {
        for (mode in listOf(ReplyMode.Manual, ReplyMode.Defer(false), ReplyMode.Defer(true))) {
            val transport = CommandTransport()
            val event = transport.slash()
            val runtime = MenuRuntime()
            val typed = runtime.registerMessageMenu<Int>("typed") {
                assertSame(event, interaction)
                val value by state(fromInput { input })
                text("Value: $value")
                actionRow { button(Action.None, "Keep") }
            }
            val unit = runtime.registerMessageMenu("unit") {
                text("Unit")
                actionRow { button(Action.None, "Keep") }
            }
            val manager = manager(transport, mode) {
                replyMenu(typed, 42)
                replyMenu(unit, ephemeral = true)
            }
            manager.handle(event)
            val expected = if (mode is ReplyMode.Defer) listOf("deferReply", "editOriginal") else listOf("reply")
            assertEquals(expected + "sendMessage", transport.calls)
            assertEquals(listOf(mode == ReplyMode.Defer(true), true), transport.replies.map { it.ephemeral })
            assertEquals(
                listOf("Value: 42", "Unit"),
                transport.replies.map {
                    MessageComponentTree.of(it.components).findAll(TextDisplay::class.java).single().content
                },
            )
        }
    }

    @Test
    fun `typed and Unit modals open initially and subsequent messages become followups`() = runTest {
        for (typed in listOf(false, true)) {
            val transport = CommandTransport()
            val event = transport.slash()
            val runtime = MenuRuntime()
            val form = runtime.registerModalMenu<String>("typed") {
                assertSame(event, interaction)
                val heading by state(fromInput { input })
                title(heading)
                text("Form")
            }
            val unit = runtime.registerModalMenu("unit") {
                title("Unit")
                text("Form")
            }
            manager(transport) {
                if (typed) replyModal(form, "Typed") else replyModal(unit)
                reply("Follow-up")
            }.handle(event)
            assertEquals(listOf("replyModal", "sendMessage"), transport.calls)
            assertEquals(if (typed) "Typed" else "Unit", transport.modals.single().title)
        }
    }

    @Test
    fun `modal replies reject deferrals prior replies and foreign acknowledgments before rendering`() = runTest {
        for (case in 0..3) {
            val transport = CommandTransport()
            var rendered = false
            val form = MenuRuntime().registerModalMenu("form") {
                rendered = true
                title("Form")
                text("Form")
            }
            val mode = when (case) {
                0 -> ReplyMode.Defer(false)
                1 -> ReplyMode.Defer(true)
                else -> ReplyMode.Manual
            }
            manager(transport, mode) {
                if (case == 2) reply("Already answered")
                if (case == 3) transport.acknowledged = true
                assertFailsWith<IllegalStateException> { replyModal(form) }
            }.handle(transport.slash())
            assertEquals(false, rendered)
            assertEquals(emptyList(), transport.modals)
        }
    }

    private fun manager(
        transport: CommandTransport,
        mode: ReplyMode = ReplyMode.Manual,
        handler: suspend SlashCommandScope.() -> Unit,
    ): CommandManager = commandManager(transport.jda) {
        global { slashCommand("audit", "Audit") { execute(mode, handler) } }
    }
}
