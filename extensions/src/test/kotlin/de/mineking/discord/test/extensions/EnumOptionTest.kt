package de.mineking.discord.test.extensions

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.CommandErrorContext
import de.mineking.discord.command.runtime.CommandErrorStage
import de.mineking.discord.command.runtime.DispatchResult
import de.mineking.discord.extensions.enumOption
import de.mineking.discord.test.command.CommandTransport
import de.mineking.discord.test.command.stringOptionMapping
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EnumOptionTest {
    private enum class Mode { Quiet, Loud }

    @Test
    fun `required enum choices preserve labels but decode canonical names and reject missing input`() = runTest {
        val transport = CommandTransport()
        val errors = mutableListOf<CommandErrorContext>()
        var invoked = false
        val manager = commandManager(transport.jda, errorHandler = { errors += this }) {
            global {
                slashCommand("audit", "Audit") {
                    val mode: CommandOption<Mode> = enumOption(
                        "mode",
                        LocalizedString("Mode", mapOf(DiscordLocale.GERMAN to "Modus")),
                        required(),
                    ) {
                        label {
                            it.name.lowercase()
                        }
                    }
                    execute {
                        assertEquals(Mode.Loud, mode.value())
                        invoked = true
                    }
                }
            }
        }
        val schema = (manager.build(CommandTarget.Global).single() as SlashCommandData).options.single()
        assertEquals(OptionType.STRING, schema.type)
        assertTrue(schema.isRequired)
        assertEquals(listOf("Quiet", "Loud"), schema.choices.map { it.asString })
        assertEquals(listOf("quiet", "loud"), schema.choices.map { it.name })
        assertEquals("Modus", schema.descriptionLocalizations.toMap()[DiscordLocale.GERMAN])
        manager.handle(transport.slash())
        assertFalse(invoked)
        assertEquals(CommandErrorStage.Decoding, errors.single().stage)
        errors.clear()
        transport.options = listOf(stringOptionMapping("mode", "Loud"))
        assertEquals(DispatchResult.Handled, manager.handle(transport.slash()))
        assertTrue(invoked)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `optional enums distinguish absence from invalid names`() = runTest {
        val transport = CommandTransport()
        val errors = mutableListOf<CommandErrorContext>()
        val observed = mutableListOf<Mode?>()
        val manager = commandManager(transport.jda, errorHandler = { errors += this }) {
            global {
                slashCommand("audit", "Audit") {
                    val mode: CommandOption<Mode?> = enumOption("mode", "Mode", optional<Mode>())
                    execute { observed += mode.value() }
                }
            }
        }
        val schema = (manager.build(CommandTarget.Global).single() as SlashCommandData).options.single()
        assertFalse(schema.isRequired)
        assertEquals(listOf("Quiet", "Loud"), schema.choices.map { it.name })
        manager.handle(transport.slash())
        transport.options = listOf(stringOptionMapping("mode", "Quiet"))
        manager.handle(transport.slash())
        assertEquals(listOf(null, Mode.Quiet), observed)
        assertTrue(errors.isEmpty())
        transport.options = listOf(stringOptionMapping("mode", "Unknown"))
        manager.handle(transport.slash())
        assertEquals(listOf(null, Mode.Quiet), observed)
        assertEquals(CommandErrorStage.Decoding, errors.single().stage)
    }
}
