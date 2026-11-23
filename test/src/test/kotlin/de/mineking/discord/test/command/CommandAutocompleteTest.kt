package de.mineking.discord.test.command

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.CommandChoice
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.AutocompleteScope
import de.mineking.discord.command.runtime.CommandErrorContext
import de.mineking.discord.command.runtime.CommandErrorStage
import de.mineking.discord.command.runtime.DispatchResult
import de.mineking.discord.test.replySharedText
import gnu.trove.map.hash.TLongObjectHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.interactions.AutoCompleteQuery
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.commands.OptionMapping
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.utils.data.DataObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CommandAutocompleteTest {
    @Test
    fun `autocomplete follows flattened routes and sees missing partial values without ordinary replies`() = runTest {
        val transport = CommandTransport().apply {
            name = "tools"
            group = "admin"
            subcommand = "users_search"
            focused = focusedQuery("Ada")
        }
        lateinit var expired: AutocompleteScope
        lateinit var category: CommandOption<String?>
        val manager = commandManager(transport.jda) {
            global {
                slashCommandGroup("tools", "Tools") {
                    slashCommandGroup("admin", "Admin") {
                        slashCommandGroup("users", "Users") {
                            slashCommand("search", "Search") {
                                category = stringOption("category", "Category", optional())
                                stringOption("query", "Query", required()) {
                                    autocomplete {
                                        expired = this
                                        assertNull(category.providedValue())
                                        assertEquals("tools/admin/users/search", logicalPath)
                                        val label = LocalizedString("Match", mapOf(DiscordLocale.ENGLISH_US to "Localized match"))
                                        listOf(CommandChoice(focusedText, label))
                                    }
                                }
                                execute { error("Autocomplete must not execute the command") }
                            }
                        }
                    }
                }
            }
        }
        assertEquals(DispatchResult.Handled, manager.handle(transport.autocomplete()))
        assertEquals(listOf("replyChoices"), transport.calls)
        assertEquals("Ada", transport.completions.single().single().asString)
        assertEquals("Localized match", transport.completions.single().single().name)
        with(expired) { assertFailsWith<IllegalStateException> { category.providedValue() } }
    }

    @Test
    fun `autocomplete errors report their route and cancellation propagates without a response`() = runTest {
        val transport = CommandTransport().apply { focused = focusedQuery("") }
        val errors = mutableListOf<CommandErrorContext>()
        var cancel = false
        lateinit var foreign: CommandOption<String?>
        val manager = commandManager(transport.jda, errorHandler = { errors += this }) {
            global {
                slashCommand("other", "Other") {
                    foreign = stringOption("category", "Category", optional())
                    execute {}
                }
                slashCommand("audit", "Audit") {
                    stringOption("query", "Query", required()) {
                        autocomplete {
                            if (cancel) throw CancellationException("cancelled")
                            foreign.providedValue()
                            emptyList()
                        }
                    }
                    execute {}
                }
            }
        }
        assertEquals(DispatchResult.Handled, manager.handle(transport.autocomplete()))
        assertEquals(CommandErrorStage.Autocomplete, errors.single().stage)
        assertEquals("audit", errors.single().logicalPath)
        assertEquals(false, errors.single().canRespond)
        assertFailsWith<IllegalStateException> { errors.single().replySharedText("Not supported") }
        assertEquals(listOf("replyChoices"), transport.calls)
        assertEquals(emptyList(), transport.completions.single())
        assertEquals(emptyList(), transport.replies)

        cancel = true
        errors.clear()
        transport.calls.clear()
        transport.completions.clear()
        assertFailsWith<CancellationException> { manager.handle(transport.autocomplete()) }
        assertEquals(emptyList(), errors)
        assertEquals(emptyList(), transport.calls)
        assertEquals(emptyList(), transport.completions)
    }

    private fun focusedQuery(value: String): AutoCompleteQuery = AutoCompleteQuery(
        OptionMapping(
            DataObject.empty().put("name", "query").put("value", value).put("type", OptionType.STRING.key),
            TLongObjectHashMap<Any>(0),
            // Scalar autocomplete input does not resolve entities or need a live JDA instance.
            null,
            null,
        ),
    )
}
