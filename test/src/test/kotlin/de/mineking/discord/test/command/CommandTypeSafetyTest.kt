package de.mineking.discord.test.command

import de.mineking.discord.test.compileConsumer
import org.intellij.lang.annotations.Language
import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CommandTypeSafetyTest {
    @Test
    fun `registration preserves native nullable adapted and defaulted types across scopes`() {
        val (result, diagnostics) = compile(
            """
            import de.mineking.discord.extensions.enumOption

            enum class Mode { First, Second }

            fun CommandRegistrationScope.audit(name: String = "audit") {
                slashCommand(name, "Audit") {
                    nsfw = false
                    val user = userOption("user", "User", required())
                    val reason = stringOption("reason", "Reason", optional())
                    val count: CommandOption<Int> = integerOption("count", "Count", optional(default = { 20 }))
                    val adapted: CommandOption<Int?> = stringOption(
                        "adapted", "Adapted", optional<Int>().mapInput<String> { it.toInt() },
                    )
                    val mode: CommandOption<Mode?> = enumOption("mode", "Mode", optional<Mode>())
                    val query = stringOption("query", "Query", required()) {
                        autocomplete {
                            val filter: String? = reason.providedValue()
                            val event: net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent = interaction
                            listOf(CommandChoice(focusedText, "Result"))
                        }
                    }
                    execute {
                        val target: net.dv8tion.jda.api.entities.User = user.value()
                        val filter: String? = reason.value()
                        val limit: Int = count.value()
                        val number: Int? = adapted.value()
                        val selected: Mode? = mode.value()
                        val text: String = query.value()
                        val event: net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent = interaction
                    }
                }
            }
            fun consumer(jda: net.dv8tion.jda.api.JDA) {
                commandManager(jda) {
                    global {
                        audit()
                        slashCommandGroup("tools", "Tools") {
                            defaultPermissions = net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions.DISABLED
                            slashCommandGroup("admin", "Admin") { audit() }
                        }
                        userCommand(de.mineking.discord.LocalizedString("Inspect")) {
                            nsfw = false
                            execute { val target: net.dv8tion.jda.api.entities.User = interaction.target }
                        }
                        messageCommand(de.mineking.discord.LocalizedString("Quote")) {
                            execute { val target: net.dv8tion.jda.api.entities.Message = interaction.target }
                        }
                    }
                    guild(123L) { audit() }
                }
            }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
    }

    @Test
    fun `invalid option types and receiver capabilities do not compile`() {
        val invalidBodies = listOf(
            """slashCommand("test", "Test") { val q: CommandOption<Int> = integerOption("count", "Count", optional()); execute {} }""",
            """slashCommand("test", "Test") { integerOption("count", "Count", required<Long>()); execute {} }""",
            """slashCommandGroup("group", "Group") { stringOption("query", "Query", required()) }""",
            """slashCommandGroup("group", "Group") { userCommand(de.mineking.discord.LocalizedString("Inspect")) { execute {} } }""",
            """slashCommand("test", "Test") { val q = stringOption("query", "Query", required()); val value = q.value(); execute {} }""",
            """slashCommand("test", "Test") { execute { slashCommand("late", "Late") { execute {} } } }""",
            """slashCommand("test", "Test") { val q = stringOption("query", "Query", optional()); execute { val value: String = q.value() } }""",
            """slashCommand("test", "Test") { integerOption("count", "Count", required()) { choice("1", "One") }; execute {} }""",
        )
        for (body in invalidBodies) {
            val (result, diagnostics) = compile(
                "fun consumer(jda: net.dv8tion.jda.api.JDA) { commandManager(jda) { global { $body } } }",
            )
            assertNotEquals(ExitCode.OK, result, "Unexpectedly compiled: $body\n$diagnostics")
        }
    }

    private fun compile(@Language("kotlin") body: String): Pair<ExitCode, String> {
        val imports = """
            import de.mineking.discord.command.*
            import de.mineking.discord.command.option.*
            import de.mineking.discord.command.runtime.*
        """.trimIndent()
        return compileConsumer("$imports\n$body\n")
    }
}
