package de.mineking.discord.test.command

import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.runtime.CommandErrorContext
import de.mineking.discord.command.runtime.DispatchResult
import de.mineking.discord.command.runtime.SlashCommandScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CommandDispatchTest {
    @Test
    fun `global commands used in guilds remain distinct from guild registrations`() = runTest {
        val transport = CommandTransport().apply { guildId = 42 }
        val calls = mutableListOf<String>()
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    execute { calls += "global" }
                }
            }
            guild(42) {
                slashCommand("audit", "Audit") {
                    execute { calls += "guild" }
                }
            }
        }
        assertEquals(DispatchResult.Handled, manager.handle(transport.slash()))
        transport.guildCommand = true
        assertEquals(DispatchResult.Handled, manager.handle(transport.slash()))
        transport.guildId = 43
        assertEquals(DispatchResult.NotRegistered, manager.handle(transport.slash()))
        assertEquals(listOf("global", "guild"), calls)
        assertTrue(transport.calls.isEmpty())
        assertTrue(!transport.acknowledged)
    }

    @Test
    fun `per-invocation optional decoding is cached and scopes expire`() = runTest {
        val transport = CommandTransport()
        var decodes = 0
        lateinit var handle: CommandOption<String>
        lateinit var expired: SlashCommandScope
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    handle = stringOption("filter", "Filter", optional()).map {
                        decodes++
                        it ?: "none"
                    }
                    execute {
                        expired = this
                        val native: net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent = interaction
                        assertSame(interaction, native)
                        assertEquals("none", handle.value())
                        assertEquals("none", handle.value())
                    }
                }
            }
        }
        coroutineScope {
            List(3) {
                async { manager.handle(transport.slash()) }
            }.forEach { it.await() }
        }
        assertEquals(3, decodes)
        with(expired) {
            assertFailsWith<IllegalStateException> { handle.value() }
        }
    }

    @Test
    fun `error handlers can resolve manager deferrals while cancellation is rethrown`() = runTest {
        val transport = CommandTransport()
        val errors = mutableListOf<CommandErrorContext>()
        val manager = commandManager(transport.jda, errorHandler = {
            errors += this
            reply("Could not run audit")
        }) {
            global {
                slashCommand("audit", "Audit") {
                    execute(ReplyMode.Defer()) { error("boom") }
                }
                slashCommand("cancel", "Cancel") {
                    execute { throw CancellationException("cancelled") }
                }
            }
        }
        assertEquals(DispatchResult.Handled, manager.handle(transport.slash()))
        assertEquals(listOf("deferReply", "editOriginal"), transport.calls)
        assertEquals("boom", errors.single().exception.message)
        transport.name = "cancel"
        assertFailsWith<CancellationException> { manager.handle(transport.slash()) }
        assertEquals(1, errors.size)
    }
}
