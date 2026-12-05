package de.mineking.discord.test.command

import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.CommandErrorHandler
import de.mineking.discord.command.runtime.SlashCommandScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CommandErrorHandlerTest {
    private val modes = listOf(ReplyMode.Manual, ReplyMode.Defer(false), ReplyMode.Defer(true))

    @Test
    fun `default errors reply privately or complete the configured deferral`() = runTest {
        for (mode in modes) {
            val transport = CommandTransport()
            manager(transport, mode).handle(transport.slash())
            val expected = if (mode is ReplyMode.Defer) listOf("deferReply", "editOriginal") else listOf("reply")
            assertEquals(expected, transport.calls)
            assertEquals("The command could not be completed.", transport.replies.single().content)
            assertEquals((mode as? ReplyMode.Defer)?.ephemeral ?: true, transport.replies.single().ephemeral)
        }
    }

    @Test
    fun `decoding failures receive the default response without invoking the command`() = runTest {
        val transport = CommandTransport()
        var executed = false
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    stringOption("required", "Required", required())
                    execute { executed = true }
                }
            }
        }
        manager.handle(transport.slash())
        assertEquals(false, executed)
        assertEquals(listOf("reply"), transport.calls)
        assertEquals("The command could not be completed.", transport.replies.single().content)
        assertTrue(transport.replies.single().ephemeral)
    }

    @Test
    fun `error handler failures preserve the original error and cancellation propagates`() = runTest {
        val transport = CommandTransport()
        val original = IllegalStateException("Original failure")
        val recovery = IllegalArgumentException("Recovery failure")
        val handler = CommandErrorHandler { throw recovery }
        manager(transport, errorHandler = handler) { throw original }.handle(transport.slash())
        assertSame(recovery, original.suppressed.single())
        assertTrue(transport.calls.isEmpty())
        val cancelled = CancellationException("Cancelled recovery")
        val cancellationHandler = CommandErrorHandler { throw cancelled }
        assertSame(
            cancelled,
            assertFailsWith<CancellationException> {
                manager(transport, errorHandler = cancellationHandler).handle(transport.slash())
            },
        )
        assertTrue(transport.calls.isEmpty())
    }

    private fun manager(
        transport: CommandTransport,
        mode: ReplyMode = ReplyMode.Manual,
        errorHandler: CommandErrorHandler = CommandErrorHandler.Default,
        handler: suspend SlashCommandScope.() -> Unit = { error("Command failure") },
    ) = commandManager(transport.jda, errorHandler) {
        global {
            slashCommand("audit", "Audit") {
                execute(mode, handler)
            }
        }
    }
}
