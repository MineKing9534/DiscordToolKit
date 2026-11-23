package de.mineking.discord.test.command

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.CommandErrorContext
import de.mineking.discord.command.runtime.CommandErrorStage
import gnu.trove.map.hash.TLongObjectHashMap
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.interactions.commands.OptionMapping
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData
import net.dv8tion.jda.api.utils.data.DataObject
import kotlin.test.Test
import kotlin.test.assertEquals

class CommandIntegerOptionTest {
    @Test
    fun `required and optional integers and longs retain their native Kotlin types`() = runTest {
        for (edge in listOf(Int.MIN_VALUE, Int.MAX_VALUE)) {
            for (present in listOf(false, true)) {
                val transport = CommandTransport()
                val wide = Int.MAX_VALUE.toLong() + 1
                transport.options = buildList {
                    add(mapping("integer", edge.toLong()))
                    add(mapping("long", wide))
                    if (present) {
                        add(mapping("optional_integer", edge.toLong()))
                        add(mapping("optional_long", wide))
                    }
                }
                var invoked = false
                val manager = commandManager(transport.jda) {
                    global {
                        slashCommand("audit", "Audit") {
                            val integer = integerOption("integer", "Integer", required())
                            val long = longOption("long", LocalizedString("Long"), required())
                            val optionalInteger = integerOption("optional_integer", LocalizedString("Integer"), optional())
                            val optionalLong = longOption("optional_long", "Long", optional())
                            execute {
                                val value: Int = integer.value()
                                val wideValue: Long = long.value()
                                val optionalValue: Int? = optionalInteger.value()
                                val optionalWide: Long? = optionalLong.value()
                                assertEquals(edge, value)
                                assertEquals(wide, wideValue)
                                assertEquals(if (present) edge else null, optionalValue)
                                assertEquals(if (present) wide else null, optionalWide)
                                invoked = true
                            }
                        }
                    }
                }
                manager.handle(transport.slash())
                assertEquals(true, invoked)
            }
        }
    }

    @Test
    fun `Int metadata and choices use exact bounds and native INTEGER values`() = runTest {
        val transport = CommandTransport()
        transport.options = listOf(mapping("count", Int.MAX_VALUE.toLong()))
        var invoked = false
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    val count = integerOption("count", LocalizedString("Count"), required()) {
                        choice(Int.MAX_VALUE, LocalizedString("Maximum"))
                    }
                    execute {
                        assertEquals(Int.MAX_VALUE, count.value())
                        invoked = true
                    }
                }
            }
        }
        val option = (manager.build(CommandTarget.Global).single() as SlashCommandData).options.single()
        assertEquals(OptionType.INTEGER, option.type)
        assertEquals(Int.MIN_VALUE.toLong(), option.toData().getLong("min_value"))
        assertEquals(Int.MAX_VALUE.toLong(), option.toData().getLong("max_value"))
        assertEquals(Int.MAX_VALUE.toLong(), option.choices.single().asLong)
        manager.handle(transport.slash())
        assertEquals(true, invoked)
    }

    @Test
    fun `oversized Int inputs fail decoding without invoking the handler`() = runTest {
        for (value in listOf(Int.MIN_VALUE.toLong() - 1, Int.MAX_VALUE.toLong() + 1)) {
            for (optional in listOf(false, true)) {
                val transport = CommandTransport().apply { options = listOf(mapping("count", value)) }
                val errors = mutableListOf<CommandErrorContext>()
                var invoked = false
                val manager = commandManager(transport.jda, errorHandler = { errors += this }) {
                    global {
                        slashCommand("audit", "Audit") {
                            if (optional) integerOption("count", "Count", optional()) else integerOption("count", "Count", required())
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

    private fun mapping(name: String, value: Long): OptionMapping = OptionMapping(
        DataObject.empty().put("name", name).put("value", value).put("type", OptionType.INTEGER.key),
        TLongObjectHashMap<Any>(0),
        null,
        null,
    )
}
