package de.mineking.discord.test.extensions

import de.mineking.discord.command.CommandManagerBuilder
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.runtime.CommandErrorHandler
import de.mineking.discord.command.runtime.CommandListener
import de.mineking.discord.command.runtime.CommandManager
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.installDiscordToolKit
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.test.command.CommandTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.entities.emoji.ApplicationEmoji
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame

class InstallerTest {
    @Test
    fun `installation exports typed results with shared runtimes and configured command errors`() = runTest {
        val transport = Transport()
        val application = Any()
        lateinit var shared: CommandManagerBuilder
        lateinit var registered: MessageMenu<Int>
        val (menu, managerProvider) = installDiscordToolKit(transport.jda, application, this) {
            registered = menus {
                val context = installationContext<Any>()
                assertSame(application, context.main)
                assertSame(this, context.menuRuntime)
                registerMessageMenu<Int>("counter") { }
            }
            menus {
                assertSame(registered.runtime, this)
            }
            commands(errorHandler = { reply("Installer error") }) {
                shared = this
                val context = installationContext<Any>()
                assertSame(application, context.main)
                assertSame(registered.runtime, context.menuRuntime)
                assertFailsWith<IllegalStateException> { context.commandManager }
                global { slashCommand("audit", "Audit") { execute { error("Failed") } } }
            }
            val provider: () -> CommandManager = commands {
                assertSame(shared, this)
                global { slashCommand("history", "History") { execute { } } }
                guild(42) { slashCommand("guild", "Guild") { execute { } } }
                val context = installationContext<Any>()
                assertFailsWith<IllegalStateException> { context.commandManager }
                val result: () -> CommandManager = { context.commandManager }
                result
            }
            registered to provider
        }
        val exported: MessageMenu<Int> = menu
        assertSame(registered, exported)
        val manager = managerProvider()
        assertSame(manager, managerProvider())
        assertEquals(listOf("audit", "history"), manager.build(CommandTarget.Global).map { it.name })
        assertEquals(listOf("guild"), manager.build(CommandTarget.Guild(42)).map { it.name })
        assertEquals(listOf("listener", "listener"), transport.operations)
        assertIs<MenuListener>(transport.listeners[0])
        assertIs<CommandListener>(transport.listeners[1])
        assertFailsWith<IllegalStateException> { shared.global { } }
        val interaction = CommandTransport()
        manager.handle(interaction.slash())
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
