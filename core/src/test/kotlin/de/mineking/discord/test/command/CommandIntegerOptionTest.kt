package de.mineking.discord.test.command

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.CommandErrorContext
import de.mineking.discord.command.runtime.CommandErrorStage
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData
import kotlin.test.Test
import kotlin.test.assertEquals

class CommandIntegerOptionTest {
    @Test
    fun `integer metadata and decoding preserve Int bounds Long range and optional absence`() = runTest {
        val transport = CommandTransport()
        val wide = Int.MAX_VALUE.toLong() + 1
        transport.options = listOf(
            longOptionMapping("count", Int.MAX_VALUE.toLong()),
            longOptionMapping("wide", wide),
            longOptionMapping("maybe", Int.MIN_VALUE.toLong()),
        )
        val optionalValues = mutableListOf<Int?>()
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    val count = integerOption("count", LocalizedString("Count"), required()) {
                        choice(Int.MAX_VALUE, LocalizedString("Maximum"))
                    }
                    val long = longOption("wide", "Wide", required())
                    val maybe = integerOption("maybe", "Maybe", optional())
                    execute {
                        val value: Int = count.value()
                        val wideValue: Long = long.value()
                        val optionalValue: Int? = maybe.value()
                        assertEquals(Int.MAX_VALUE, value)
                        assertEquals(wide, wideValue)
                        optionalValues += optionalValue
                    }
                }
            }
        }
        val metadata = (manager.build(CommandTarget.Global).single() as SlashCommandData).options
        assertEquals(listOf(true, true, false), metadata.map { it.isRequired })
        val option = metadata.first()
        assertEquals(OptionType.INTEGER, option.type)
        assertEquals(Int.MIN_VALUE.toLong(), option.toData().getLong("min_value"))
        assertEquals(Int.MAX_VALUE.toLong(), option.toData().getLong("max_value"))
        assertEquals(Int.MAX_VALUE.toLong(), option.choices.single().asLong)
        manager.handle(transport.slash())
        transport.options = transport.options.filterNot { it.name == "maybe" }
        manager.handle(transport.slash())
        assertEquals(listOf(Int.MIN_VALUE, null), optionalValues)
    }

    @Test
    fun `oversized Int inputs fail decoding without invoking the handler`() = runTest {
        for (value in listOf(Int.MIN_VALUE.toLong() - 1, Int.MAX_VALUE.toLong() + 1)) {
            val transport = CommandTransport().apply { options = listOf(longOptionMapping("count", value)) }
            val errors = mutableListOf<CommandErrorContext>()
            var invoked = false
            val manager = commandManager(transport.jda, errorHandler = { errors += this }) {
                global {
                    slashCommand("audit", "Audit") {
                        integerOption("count", "Count", required())
                        execute { invoked = true }
                    }
                }
            }
            manager.handle(transport.slash())
            assertEquals(false, invoked)
            assertEquals(CommandErrorStage.Decoding, errors.single().stage)
        }
    }
}
