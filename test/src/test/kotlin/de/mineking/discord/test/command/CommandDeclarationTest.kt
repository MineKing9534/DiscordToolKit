package de.mineking.discord.test.command

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandManagerBuilder
import de.mineking.discord.command.CommandSettingsScope
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.CommandErrorContext
import de.mineking.discord.command.runtime.CommandErrorHandler
import de.mineking.discord.command.runtime.DispatchResult
import gnu.trove.map.hash.TLongObjectHashMap
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions
import net.dv8tion.jda.api.interactions.commands.OptionMapping
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData
import net.dv8tion.jda.api.utils.data.DataObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandDeclarationTest {
    @Test
    fun `Unicode combining marks are accepted in command group and option names`() {
        val manager = commandManager(CommandTransport().jda) {
            global {
                slashCommand("हिंदी", "Hindi") {
                    stringOption("भाषा", "Language", optional())
                    execute { }
                }
                slashCommandGroup("समूह", "Group") {
                    slashCommandGroup("भाषा", "Language") {
                        slashCommand("पढ़ें", "Read") { execute { } }
                    }
                }
            }
        }
        val commands = manager.build(CommandTarget.Global).map { it as SlashCommandData }
        assertEquals("भाषा", commands.single { it.name == "हिंदी" }.options.single().name)
        val group = commands.single { it.name == "समूह" }.subcommandGroups.single()
        assertEquals("भाषा", group.name)
        assertEquals("पढ़ें", group.subcommands.single().name)
        for (name in listOf("Uppercase", "has space", "😀")) {
            assertFailsWith<IllegalArgumentException> {
                commandManager(CommandTransport().jda) {
                    global { slashCommand(name, "Invalid") { execute { } } }
                }
            }
        }
    }

    @Test
    fun `commands override fields independently while inheriting final target defaults`() {
        val contexts = mutableSetOf(InteractionContextType.PRIVATE_CHANNEL)
        val integrations = mutableSetOf(IntegrationType.USER_INSTALL)
        val scopes = mutableListOf<CommandSettingsScope>()
        val builder = CommandManagerBuilder(CommandTransport().jda)
        builder.global {
            slashCommand("custom", "Custom") {
                scopes += this
                defaultPermissions = DefaultMemberPermissions.ENABLED
                interactionContexts = contexts
                integrationTypes = integrations
                nsfw = false
                execute { }
            }
            slashCommand("inherited", "Inherited") { execute { } }
            userCommand(LocalizedString("Inspect")) {
                scopes += this
                nsfw = false
                execute { }
            }
            messageCommand(LocalizedString("Quote")) {
                scopes += this
                interactionContexts = setOf(InteractionContextType.GUILD)
                execute { }
            }
            slashCommandGroup("tools", "Tools") {
                scopes += this
                defaultPermissions = DefaultMemberPermissions.ENABLED
                slashCommand("audit", "Audit") { execute { } }
            }
        }
        contexts.clear()
        integrations.clear()
        builder.global {
            defaultPermissions = DefaultMemberPermissions.DISABLED
            interactionContexts = setOf(InteractionContextType.BOT_DM)
            nsfw = true
        }
        val data = builder.build().build(CommandTarget.Global).associateBy { it.name }
        val custom = data.getValue("custom")
        assertEquals(DefaultMemberPermissions.ENABLED.permissionsRaw, custom.defaultPermissions.permissionsRaw)
        assertEquals(setOf(InteractionContextType.PRIVATE_CHANNEL), custom.contexts)
        assertEquals(setOf(IntegrationType.USER_INSTALL), custom.integrationTypes)
        assertFalse(custom.isNSFW)
        val inherited = data.getValue("inherited")
        assertEquals(DefaultMemberPermissions.DISABLED.permissionsRaw, inherited.defaultPermissions.permissionsRaw)
        assertEquals(setOf(InteractionContextType.BOT_DM), inherited.contexts)
        assertEquals(setOf(IntegrationType.GUILD_INSTALL), inherited.integrationTypes)
        assertTrue(inherited.isNSFW)
        val user = data.getValue("Inspect")
        assertFalse(user.isNSFW)
        assertEquals(inherited.defaultPermissions.permissionsRaw, user.defaultPermissions.permissionsRaw)
        assertEquals(inherited.contexts, user.contexts)
        val message = data.getValue("Quote")
        assertEquals(setOf(InteractionContextType.GUILD), message.contexts)
        assertTrue(message.isNSFW)
        val group = data.getValue("tools")
        assertEquals(DefaultMemberPermissions.ENABLED.permissionsRaw, group.defaultPermissions.permissionsRaw)
        assertEquals(inherited.contexts, group.contexts)
        assertTrue(group.isNSFW)
        for (scope in scopes) {
            assertFailsWith<IllegalStateException> { scope.nsfw = false }
            assertFailsWith<IllegalStateException> { scope.interactionContexts = null }
        }
    }

    @Test
    fun `native options publish requirements and allow optional omission`() = runTest {
        val transport = CommandTransport()
        val errors = mutableListOf<CommandErrorContext>()
        var invoked = false
        val manager = commandManager(transport.jda, errorHandler = CommandErrorHandler { errors += this }) {
            global {
                slashCommand("audit", "Audit") {
                    val input = stringOption("input", "Input", required())
                    val count = integerOption("count", "Count", optional())
                    val user = userOption("user", "User", optional())
                    execute {
                        assertEquals("hello", input.value())
                        assertNull(count.value())
                        assertNull(user.value())
                        invoked = true
                    }
                }
            }
        }
        val metadata = manager.build(CommandTarget.Global).single() as SlashCommandData
        assertEquals(listOf(OptionType.STRING, OptionType.INTEGER, OptionType.USER), metadata.options.map { it.type })
        assertEquals(listOf(true, false, false), metadata.options.map { it.isRequired })
        transport.options = listOf(
            OptionMapping(
                DataObject.empty().put("name", "input").put("type", OptionType.STRING.key).put("value", "hello"),
                TLongObjectHashMap<Any>(0),
                null,
                null,
            ),
        )
        assertEquals(DispatchResult.Handled, manager.handle(transport.slash()))
        assertTrue(invoked)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `input adapters compose preserve optionality and skip missing values`() = runTest {
        val transport = CommandTransport()
        val errors = mutableListOf<CommandErrorContext>()
        val observed = mutableListOf<Int?>()
        var transforms = 0
        val manager = commandManager(transport.jda, errorHandler = CommandErrorHandler { errors += this }) {
            global {
                slashCommand("audit", "Audit") {
                    val requirement = optional<Int>()
                        .mapInput<Long> {
                            transforms++
                            it.toInt()
                        }
                        .mapInput<String> { it.toLong() }
                    val option = stringOption("value", "Value", requirement)
                    execute {
                        val value = option.value()
                        assertEquals(value, option.value())
                        observed += value
                    }
                }
            }
        }
        assertFalse((manager.build(CommandTarget.Global).single() as SlashCommandData).options.single().isRequired)
        manager.handle(transport.slash())
        assertEquals(0, transforms)
        transport.options = listOf(
            OptionMapping(
                DataObject.empty().put("name", "value").put("type", OptionType.STRING.key).put("value", "42"),
                TLongObjectHashMap<Any>(0),
                null,
                null,
            ),
        )
        manager.handle(transport.slash())
        assertEquals(listOf(null, 42), observed)
        assertEquals(1, transforms)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `defaulted optional values remain optional and use the default only when omitted`() = runTest {
        val transport = CommandTransport()
        val errors = mutableListOf<CommandErrorContext>()
        val observed = mutableListOf<Int>()
        var transforms = 0
        var defaults = 0
        val manager = commandManager(transport.jda, errorHandler = CommandErrorHandler { errors += this }) {
            global {
                slashCommand("audit", "Audit") {
                    val limit = stringOption(
                        "limit",
                        "Limit",
                        optional(default = {
                            defaults++
                            check(interaction.getOption("limit") == null)
                            yield()
                            20
                        }).mapInput<String> {
                            transforms++
                            checkNotNull(interaction.getOption("limit"))
                            yield()
                            it.toInt()
                        },
                    ).map {
                        check(interaction.getOption("limit") == null || it > 0)
                        yield()
                        it * 2
                    }
                    execute { observed += limit.value() }
                }
            }
        }
        val metadata = manager.build(CommandTarget.Global).single() as SlashCommandData
        assertFalse(metadata.options.single().isRequired)
        manager.handle(transport.slash())
        assertEquals(listOf(40), observed)
        assertEquals(0, transforms)
        assertEquals(1, defaults)
        transport.options = listOf(
            OptionMapping(
                DataObject.empty().put("name", "limit").put("type", OptionType.STRING.key).put("value", "42"),
                TLongObjectHashMap<Any>(0),
                null,
                null,
            ),
        )
        manager.handle(transport.slash())
        assertEquals(listOf(40, 84), observed)
        assertEquals(1, transforms)
        assertEquals(1, defaults)
        assertTrue(errors.isEmpty())
    }
}
