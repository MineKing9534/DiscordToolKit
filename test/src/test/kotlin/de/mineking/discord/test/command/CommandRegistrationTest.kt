package de.mineking.discord.test.command

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandManagerBuilder
import de.mineking.discord.command.CommandRegistrationScope
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.RootCommandRegistrationScope
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.DispatchResult
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith

class CommandRegistrationTest {
    @Test
    fun `public builder accumulates targets and is consumed once`() {
        val transport = CommandTransport()
        val builder = CommandManagerBuilder(transport.jda)
        lateinit var registration: RootCommandRegistrationScope
        builder.global {
            registration = this
            slashCommand("audit", "Audit") { execute { } }
        }
        builder.global { slashCommand("history", "History") { execute { } } }
        builder.guild(42) { slashCommand("first", "First") { execute { } } }
        builder.guild(42) { slashCommand("second", "Second") { execute { } } }
        val manager = builder.build()
        assertEquals(listOf("audit", "history"), manager.build(CommandTarget.Global).map { it.name })
        assertEquals(listOf("first", "second"), manager.build(CommandTarget.Guild(42)).map { it.name })
        assertFailsWith<IllegalStateException> { builder.global { } }
        assertFailsWith<IllegalStateException> { registration.slashCommand("late", "Late") { execute { } } }
        assertFailsWith<IllegalStateException> { builder.build() }
        assertEquals(emptyList(), transport.calls)
    }

    private fun CommandRegistrationScope.commandMetadataAudit(name: String = "audit") {
        slashCommand(name, "Audit record") {
            val user = userOption("user", "User", optional())
            execute { user.value() }
        }
    }

    @Test
    fun `reusable registrations lower arbitrarily deep without alias machinery`() = runTest {
        val transport = CommandTransport()
        val manager = commandManager(transport.jda) {
            global {
                commandMetadataAudit()
                commandMetadataAudit("history")
                slashCommandGroup("tools", "Tools") {
                    commandMetadataAudit()
                    slashCommandGroup("admin", "Administration") {
                        slashCommandGroup("users", "Users") {
                            slashCommandGroup("history", "History") { commandMetadataAudit() }
                        }
                        slashCommand("status", "Status") {
                            execute { }
                        }
                    }
                }
            }
            guild(42) { commandMetadataAudit() }
        }
        val data = manager.build(CommandTarget.Global).associateBy { it.name }
        assertEquals(setOf("audit", "history", "tools"), data.keys)
        val tools = data.getValue("tools") as SlashCommandData
        assertEquals(listOf("audit"), tools.subcommands.map { it.name })
        val admin = tools.subcommandGroups.single()
        assertEquals("admin", admin.name)
        assertEquals(listOf("users_history_audit", "status"), admin.subcommands.map { it.name })
        assertEquals("Administration", admin.description)
        assertEquals("Audit record", admin.subcommands.first().description)
        assertEquals(listOf("audit"), manager.build(CommandTarget.Guild(42)).map { it.name })
        transport.name = "tools"
        transport.group = "admin"
        transport.subcommand = "users_history_audit"
        assertEquals(DispatchResult.Handled, manager.handle(transport.slash()))
    }

    @Test
    fun `invalid and incomplete declarations fail before a manager is exposed`() {
        val declarations: List<RootCommandRegistrationScope.() -> Unit> = listOf(
            { slashCommand("missing", "Missing") { } },
            {
                slashCommand("twice", "Twice") {
                    execute { }
                    execute { }
                }
            },
            { slashCommandGroup("empty", "Empty") { } },
            {
                commandMetadataAudit()
                commandMetadataAudit()
            },
            {
                slashCommand("UPPER", "Invalid") {
                    execute { }
                }
            },
            {
                slashCommand("bad", LocalizedString("Valid", mapOf(DiscordLocale.GERMAN to ""))) {
                    execute { }
                }
            },
            {
                slashCommand("bad", "Invalid") {
                    stringOption("input", "Input", required()) {
                        choice("a", "A")
                        autocomplete { emptyList() }
                    }
                    execute { }
                }
            },
            {
                slashCommandGroup("root", "Root") {
                    slashCommandGroup("group", "Group") {
                        slashCommandGroup("x".repeat(20), "Deep") { commandMetadataAudit("y".repeat(20)) }
                    }
                }
            },
        )
        for (declaration in declarations) {
            assertFails { commandManager(CommandTransport().jda) { global(declaration) } }
        }
    }
}
