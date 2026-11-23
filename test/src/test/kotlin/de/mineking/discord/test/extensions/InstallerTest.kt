package de.mineking.discord.test.extensions

import de.mineking.discord.command.CommandManagerBuilder
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.command.option.required
import de.mineking.discord.command.runtime.CommandErrorHandler
import de.mineking.discord.command.runtime.CommandListener
import de.mineking.discord.command.runtime.CommandManager
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.installDiscordToolKit
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.command.CommandTransport
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.emoji.ApplicationEmoji
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

class InstallerTest {
    private data class Application(val name: String)
    private data class Menus(val counter: MessageMenu<Int>, val settings: MessageMenu<Unit>)
    private class Commands(val counter: MessageMenu<Int>)
    private data class Features(val menus: Menus, val commands: Commands)

    @Test
    fun `installation exports typed menus and application objects sharing one runtime`() = runTest {
        val transport = Transport()
        val application = Application("Example")
        val features = installDiscordToolKit(transport.jda, application, this) {
            val registered = menus {
                val context = installationContext<Application>()
                assertSame(application, context.main)
                assertSame(this, context.menuRuntime)
                val counter = registerMessageMenu<Int>("counter") {
                    val count by state(fromInput { input })
                    text("${context.main.name}: $count")
                    actionRow { button(Action.None, "Keep") }
                }
                val settings = registerMessageMenu("settings") {
                    text("Settings")
                    actionRow { button(Action.None, "Keep") }
                }
                Menus(counter, settings)
            }
            menus {
                assertSame(registered.counter.runtime, this)
            }
            emojis { }
            Features(registered, Commands(registered.counter))
        }
        assertSame(features.menus.counter, features.commands.counter)
        assertSame(features.menus.counter.runtime, features.menus.settings.runtime)
        assertEquals(listOf("emojis", "listener"), transport.operations)
        assertIs<MenuListener>(transport.listeners.single())
        val runtime = features.menus.counter.runtime
        val counter = runtime.create(features.menus.counter, 42, testMenuContext())
        val settings = runtime.create(features.menus.settings, testMenuContext())
        assertEquals(listOf("Example: 42"), MessageComponentTree.of(counter.components).findAll(TextDisplay::class.java).map { it.content })
        assertEquals(listOf("Settings"), MessageComponentTree.of(settings.components).findAll(TextDisplay::class.java).map { it.content })
    }

    @Test
    fun `repeated command sections export typed results and initialize one manager and listener`() = runTest {
        val transport = Transport()
        val application = Application("Commands")
        lateinit var shared: CommandManagerBuilder
        lateinit var option: CommandOption<String>
        val managerProvider = installDiscordToolKit(transport.jda, application, this) {
            val exported: CommandOption<String> = commands {
                shared = this
                val context = installationContext<Application>()
                assertSame(application, context.main)
                assertFailsWith<IllegalStateException> { context.commandManager }
                global {
                    slashCommand("audit", "Audit") {
                        option = stringOption("text", "Text", required())
                        execute { }
                    }
                }
                option
            }
            assertSame(option, exported)
            commands {
                assertSame(shared, this)
                global { slashCommand("history", "History") { execute { } } }
                guild(42) { slashCommand("guild", "Guild") { execute { } } }
                val context = installationContext<Application>()
                val provider: () -> CommandManager = { context.commandManager }
                provider
            }
        }
        val manager = managerProvider()
        assertSame(manager, managerProvider())
        assertEquals(listOf("audit", "history"), manager.build(CommandTarget.Global).map { it.name })
        assertEquals(listOf("guild"), manager.build(CommandTarget.Guild(42)).map { it.name })
        assertEquals(listOf("listener"), transport.operations)
        assertIs<CommandListener>(transport.listeners.single())
        assertFailsWith<IllegalStateException> { shared.global { } }
    }

    @Test
    fun `installed commands use the configured error handler`() = runTest {
        val transport = Transport()
        val managerProvider = installDiscordToolKit(transport.jda, this) {
            commands(errorHandler = { reply("Installer error") }) {
                global { slashCommand("audit", "Audit") { execute { error("Failed") } } }
                val context = installationContext<Unit>()
                val provider: () -> CommandManager = { context.commandManager }
                provider
            }
        }
        val interaction = CommandTransport()
        managerProvider().handle(interaction.slash())
        assertEquals(listOf("reply"), interaction.calls)
        assertEquals("Installer error", interaction.replies.single().content)
    }

    @Test
    fun `duplicate command declarations and late error policies fail before attaching listeners`() = runTest {
        val duplicate = Transport()
        assertFailsWith<IllegalArgumentException> {
            installDiscordToolKit(duplicate.jda, this) {
                commands { global { slashCommand("audit", "Audit") { execute { } } } }
                commands { global { slashCommand("audit", "Duplicate") { execute { } } } }
            }
        }
        assertEquals(emptyList(), duplicate.listeners)
        val latePolicy = Transport()
        val latePolicyError = assertFailsWith<IllegalArgumentException> {
            installDiscordToolKit(latePolicy.jda, this) {
                commands { }
                commands(errorHandler = CommandErrorHandler.Default) { }
            }
        }
        assertEquals("Cannot configure errorHandler for an existing CommandManagerBuilder", latePolicyError.message)
        assertEquals(emptyList(), latePolicy.listeners)
        val invalid = Transport()
        assertFailsWith<IllegalArgumentException> {
            installDiscordToolKit(invalid.jda, this) {
                menus { registerMessageMenu("menu") { } }
                emojis { }
                commands { global { slashCommand("UPPER", "Invalid") { execute { } } } }
                Any()
            }
        }
        assertEquals(emptyList(), invalid.listeners)
        assertEquals(emptyList(), invalid.operations)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `configuration result is returned only after asynchronous initialization completes`() = runTest {
        val transport = Transport()
        transport.emojiResult = CompletableFuture()
        val exported = Any()
        val installation = async {
            installDiscordToolKit(transport.jda, this@runTest) {
                menus { registerMessageMenu("menu") { } }
                commands { }
                emojis { }
                exported
            }
        }
        runCurrent()
        assertEquals(listOf("emojis"), transport.operations)
        assertFalse(installation.isCompleted)
        assertEquals(emptyList(), transport.listeners)
        transport.emojiResult.complete(emptyList())
        assertSame(exported, installation.await())
        assertEquals(listOf("emojis", "listener", "listener"), transport.operations)
        assertIs<MenuListener>(transport.listeners[0])
        assertIs<CommandListener>(transport.listeners[1])
    }

    @Test
    fun `initialization failure propagates instead of returning the configuration result`() = runTest {
        val transport = Transport()
        val failure = IllegalStateException("Emoji retrieval failed")
        transport.emojiResult = CompletableFuture.failedFuture(failure)
        assertSame(
            failure,
            assertFailsWith<IllegalStateException> {
                installDiscordToolKit(transport.jda, this) {
                    menus { registerMessageMenu("menu") { } }
                    commands { }
                    emojis { }
                    Any()
                }
            },
        )
        assertEquals(emptyList(), transport.listeners)
    }

    @Test
    fun `Unit and nullable configuration results are supported without a main object`() = runTest {
        val transport = Transport()
        val unit = installDiscordToolKit(transport.jda, this) {
            val section: Unit = menus {
                assertEquals(Unit, installationContext().main)
                registerMessageMenu("unit") { }
            }
            assertEquals(Unit, section)
        }
        assertEquals(Unit, unit)
        val nullable: String? = installDiscordToolKit(transport.jda, this) { null }
        assertNull(nullable)
    }

    context(context: DiscordToolKitContext<T>)
    private fun <T> installationContext(): DiscordToolKitContext<T> = context

    private class Transport {
        val operations = mutableListOf<String>()
        val listeners = mutableListOf<Any>()
        var emojiResult: CompletableFuture<List<ApplicationEmoji>> = CompletableFuture.completedFuture(emptyList())
        val jda = proxy(JDA::class.java) { name, args, returnType ->
            when (name) {
                "addEventListener" -> {
                    operations += "listener"
                    listeners.addAll((args!![0] as Array<*>).filterNotNull())
                    null
                }
                "retrieveApplicationEmojis" -> {
                    operations += "emojis"
                    proxy(returnType) { action, _, _ ->
                        when (action) {
                            "submit" -> emojiResult
                            else -> error("Unexpected emoji retrieval call: $action")
                        }
                    }
                }
                else -> error("Unexpected JDA call: $name")
            }
        } as JDA

        private fun proxy(type: Class<*>, call: (String, Array<out Any?>?, Class<*>) -> Any?): Any = Proxy.newProxyInstance(
            type.classLoader,
            arrayOf(type),
        ) { self, method, args ->
            when (method.name) {
                "toString" -> "Test${type.simpleName}"
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args?.firstOrNull()
                else -> call(method.name, args, method.returnType)
            }
        }
    }
}
