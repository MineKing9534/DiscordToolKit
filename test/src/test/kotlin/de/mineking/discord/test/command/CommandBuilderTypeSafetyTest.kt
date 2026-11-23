package de.mineking.discord.test.command

import de.mineking.discord.test.compileConsumer
import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CommandBuilderTypeSafetyTest {
    @Test
    fun `public handles retain native required optional and mapped types`() {
        val (result, diagnostics) = compile(
            """
            fun CommandRegistrationScope.reusable() {
                val registered: Unit = slashCommand("audit", "Audit") {
                    val text: CommandOption<String> = stringOption("text", "Text", required())
                    val optional: CommandOption<String?> = stringOption("optional", "Optional", optional())
                    val integer: CommandOption<Int> = integerOption("integer", "Integer", required())
                    val optionalInteger: CommandOption<Int?> = integerOption("optional_integer", "Integer", optional())
                    val long: CommandOption<Long> = longOption("long", "Long", required())
                    val optionalLong: CommandOption<Long?> = longOption("optional_long", "Long", optional())
                    val number: CommandOption<Double?> = numberOption("number", "Number", optional())
                    val user: CommandOption<net.dv8tion.jda.api.entities.User> = userOption("user", "User", required())
                    val mapped: CommandOption<Int> = text.map { it.length }
                    execute {
                        val event: SlashCommandInteractionEvent = interaction
                        val value: String = text.value()
                        val missing: String? = optional.value()
                        val count: Int = mapped.value()
                        val integerValue: Int = integer.value()
                        val optionalIntegerValue: Int? = optionalInteger.value()
                        val longValue: Long = long.value()
                        val optionalLongValue: Long? = optionalLong.value()
                    }
                }
            }
            fun RootCommandRegistrationScope.contexts() {
                userCommand("Inspect") { execute { val target: net.dv8tion.jda.api.entities.User = interaction.target } }
                messageCommand("Quote") { execute { val target: net.dv8tion.jda.api.entities.Message = interaction.target } }
            }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
    }

    @Test
    fun `receiver capabilities are separated at compile time`() {
        val invalid = listOf(
            "fun CommandRegistrationScope.bad() { userCommand(\"User\") { execute { } } }",
            "fun outside(option: CommandOption<String>) = option.value()",
        )
        assertRejected(invalid)
    }

    @Test
    fun `integer and long builders reject mismatched native types`() {
        assertRejected(
            listOf(
                "fun SlashCommandBuilder.bad() { val wrong: CommandOption<Long> = integerOption(\"count\", \"Count\", required()) }",
                "fun SlashCommandBuilder.bad() { val wrong: CommandOption<Int> = longOption(\"count\", \"Count\", required()) }",
                "fun SlashCommandBuilder.bad() { integerOption(\"count\", \"Count\", required()) { choice(1L, \"One\") } }",
            ),
        )
    }

    private fun assertRejected(sources: List<String>) {
        for (source in sources) {
            val (result, diagnostics) = compile(source)
            assertNotEquals(ExitCode.OK, result, "Unexpectedly compiled: $source\n$diagnostics")
        }
    }

    private fun compile(body: String): Pair<ExitCode, String> {
        return compileConsumer(
            """
            import de.mineking.discord.command.*
            import de.mineking.discord.command.option.*
            import de.mineking.discord.command.runtime.*
            import net.dv8tion.jda.api.events.interaction.command.*
            $body
            """.trimIndent(),
        )
    }
}
