package de.mineking.discord.test.emoji

import de.mineking.discord.emoji.EmojiKey
import de.mineking.discord.emoji.EmojiManagerImpl
import de.mineking.discord.emoji.EmojiProvider
import de.mineking.discord.emoji.EmojiRegistrar
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.entities.Icon
import net.dv8tion.jda.api.entities.emoji.ApplicationEmoji
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EmojiManagerTest {
    private data class Key(override val discordName: String) : EmojiKey

    private class Transport {
        val current = mutableListOf<ApplicationEmoji>()
        val operations = mutableListOf<String>()
        var uploadFailure: Throwable? = null
        private var nextId = 1L
        val jda = proxy(JDA::class.java) { method, args ->
            when (method.name) {
                "retrieveApplicationEmojis" -> request(method.returnType) { current.toList() }
                "createApplicationEmoji" -> request(method.returnType) {
                    uploadFailure?.let { throw it }
                    val name = args!![0] as String
                    operations += "create:$name"
                    existing(name)
                }
                else -> error("Unexpected JDA call: ${method.name}")
            }
        } as JDA

        fun existing(name: String): ApplicationEmoji {
            val id = nextId++
            val emoji = proxy(ApplicationEmoji::class.java) { method, _ ->
                when (method.name) {
                    "getName" -> name
                    "getIdLong" -> id
                    "delete" -> request(method.returnType) {
                        operations += "delete:$name"
                        current.removeAll { it.idLong == id }
                        null
                    }
                    else -> error("Unexpected emoji call: ${method.name}")
                }
            } as ApplicationEmoji
            current += emoji
            return emoji
        }

        private fun request(type: Class<*>, result: () -> Any?): Any = proxy(type) { method, _ ->
            when (method.name) {
                "submit" -> try {
                    CompletableFuture.completedFuture(result())
                } catch (failure: IllegalStateException) {
                    CompletableFuture.failedFuture<Any?>(failure)
                }
                else -> error("Unexpected request call: ${method.name}")
            }
        }

        private fun proxy(type: Class<*>, call: (Method, Array<out Any?>?) -> Any?): Any = Proxy.newProxyInstance(
            type.classLoader,
            arrayOf(type),
        ) { self, method, args ->
            when (method.name) {
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "Test${type.simpleName}"
                else -> call(method, args)
            }
        }
    }

    @Test
    fun `source replacement and fingerprint reuse clean stale names without redundant uploads`() = runTest {
        val transport = Transport()
        val key = Key("counter")
        val old = transport.existing(expectedName(key, image()))
        val unsuffixed = transport.existing(key.discordName)
        val unrelated = transport.existing("other")
        val backup = transport.existing("counter_backup")
        val icon = image(changed = true)
        val updated = manager(transport, key to icon).initialize()[key]
        assertEquals(expectedName(key, icon), updated.name)
        assertEquals(listOf(updated), transport.current)
        assertEquals(
            listOf(
                "delete:${unsuffixed.name}",
                "delete:${unrelated.name}",
                "delete:${backup.name}",
                "create:${updated.name}",
                "delete:${old.name}",
            ),
            transport.operations,
        )
        transport.operations.clear()
        val stale = transport.existing(expectedName(key, icon).dropLast(12) + "deadbeefdead")
        assertSame(updated, manager(transport, key to icon).initialize()[key])
        assertEquals(listOf("delete:${stale.name}"), transport.operations)
        assertEquals(listOf(updated), transport.current)
    }

    @Test
    fun `stale fingerprints are removed even when they match another logical name`() = runTest {
        val transport = Transport()
        val first = Key("a")
        val second = Key("a_deadbeefdead")
        val stale = transport.existing(second.discordName)
        val resolved = manager(transport, first to image(), second to image()).initialize()
        assertTrue("delete:${stale.name}" in transport.operations)
        assertEquals(setOf(resolved[first], resolved[second]), transport.current.toSet())
    }

    @Test
    fun `failed uploads preserve the previous registered emoji after unregistered cleanup`() = runTest {
        val transport = Transport()
        val key = Key("counter")
        val old = transport.existing(expectedName(key, image(changed = true)))
        val unrelated = transport.existing("manual")
        val failure = IllegalStateException("Upload failed")
        transport.uploadFailure = failure
        val reported = assertFailsWith<IllegalStateException> { manager(transport, key to image()).initialize() }
        assertEquals(failure.message, reported.message)
        assertEquals(listOf(old), transport.current)
        assertEquals(listOf("delete:${unrelated.name}"), transport.operations)
    }

    @Test
    fun `bases at the length limit remain readable and distinct`() = runTest {
        val transport = Transport()
        val first = Key("a".repeat(13) + "b")
        val second = Key("a".repeat(13) + "c")
        val icon = image()
        val resolved = manager(transport, first to icon, second to icon).initialize()
        assertEquals(expectedName(first, icon), resolved[first].name)
        assertEquals(expectedName(second, icon), resolved[second].name)
        assertEquals(2, transport.current.map { it.name }.toSet().size)
        assertTrue(transport.current.all { it.name.length == 32 })
    }

    @Test
    fun `an empty registry deletes every application emoji`() = runTest {
        val transport = Transport()
        val removed = transport.existing(expectedName(Key("removed"), image()))
        val unrelated = transport.existing("manual")
        val shortPrefix = transport.existing("x_deadbeefdead")
        val invalidHash = transport.existing("manual_deadbeefdead0")
        manager(transport).initialize()
        assertTrue(transport.current.isEmpty())
        assertEquals(
            listOf("delete:${removed.name}", "delete:${unrelated.name}", "delete:${shortPrefix.name}", "delete:${invalidHash.name}"),
            transport.operations,
        )
    }

    @Test
    fun `logical names namespaces and base lengths are validated before synchronization`() {
        val transport = Transport()
        for (name in listOf("", "invalid-name")) {
            assertFailsWith<IllegalArgumentException> { manager(transport, Key(name) to image()) }
        }
        val manager = EmojiManagerImpl(transport.jda)
        for (namespace in listOf("", "invalid-name", "é", "name\n")) {
            val failure = assertFailsWith<IllegalArgumentException> {
                manager.register(registrar(namespace = namespace))
            }
            assertTrue(failure.message.orEmpty().contains("Invalid emoji namespace"))
        }
        manager.register(registrar(namespace = "Valid_123"))
        val failure = assertFailsWith<IllegalArgumentException> {
            manager.register(registrar(Key("a".repeat(15)) to image(), namespace = "test"))
        }
        assertTrue(failure.message.orEmpty().contains("namespace_name must be at most 19 characters"))
        assertTrue(transport.operations.isEmpty())
    }

    @Test
    fun `namespaces independently reuse replace and remove the same logical name`() = runTest {
        val transport = Transport()
        val first = Key("abc")
        val second = object : EmojiKey {
            override val discordName = "abc"
        }
        val icon = image()
        val initial = EmojiManagerImpl(transport.jda).also {
            it.register(registrar(first to icon, namespace = "first"))
            it.register(registrar(second to icon, namespace = "second"))
        }.initialize()
        assertEquals(expectedName(first, icon, "first"), initial[first].name)
        assertEquals(expectedName(second, icon, "second"), initial[second].name)
        assertEquals(2, transport.current.map { it.name }.toSet().size)
        assertTrue(transport.current.all { it.name.matches(Regex("[A-Za-z0-9_]{2,32}")) })

        transport.operations.clear()
        val restarted = EmojiManagerImpl(transport.jda).also {
            // Reversing registration order must not change either identity.
            it.register(registrar(second to icon, namespace = "second"))
            it.register(registrar(first to icon, namespace = "first"))
        }.initialize()
        assertSame(initial[first], restarted[first])
        assertSame(initial[second], restarted[second])
        assertTrue(transport.operations.isEmpty())

        val changed = image(changed = true)
        val updated = EmojiManagerImpl(transport.jda).also {
            it.register(registrar(first to changed, namespace = "first"))
            it.register(registrar(second to icon, namespace = "second"))
        }.initialize()
        assertSame(initial[second], updated[second])
        assertEquals(
            listOf("create:${updated[first].name}", "delete:${initial[first].name}"),
            transport.operations,
        )
        assertEquals(setOf(updated[first], updated[second]), transport.current.toSet())

        transport.operations.clear()
        EmojiManagerImpl(transport.jda).also {
            it.register(registrar(second to icon, namespace = "second"))
        }.initialize()
        assertEquals(listOf("delete:${updated[first].name}"), transport.operations)
        assertEquals(listOf(updated[second]), transport.current)
    }

    @Test
    fun `key logical name and literal base collisions are rejected`() {
        val transport = Transport()
        val key = Key("abc")
        val manager = EmojiManagerImpl(transport.jda)
        manager.register(registrar(key to image(), namespace = "first"))
        assertFailsWith<IllegalArgumentException> {
            manager.register(registrar(Key("abc") to image(), namespace = "second"))
        }
        val distinct = object : EmojiKey {
            override val discordName = "abc"
        }
        assertFailsWith<IllegalArgumentException> {
            manager.register(registrar(distinct to image(), namespace = "first"))
        }
        manager.register(registrar(Key("b_c") to image(), namespace = "a"))
        assertFailsWith<IllegalArgumentException> {
            manager.register(registrar(Key("c") to image(), namespace = "a_b"))
        }
        assertTrue(transport.operations.isEmpty())
    }

    private fun manager(transport: Transport, vararg entries: Pair<EmojiKey, Icon>): EmojiManagerImpl =
        EmojiManagerImpl(transport.jda).also { it.register(registrar(*entries)) }

    private fun registrar(
        vararg entries: Pair<EmojiKey, Icon>,
        namespace: String = "test",
    ): EmojiRegistrar = object : EmojiRegistrar {
        override val namespace = namespace
        override val emojis = entries.associate { (key, icon) ->
            key to object : EmojiProvider {
                override fun getImage(): Icon = icon
            }
        }
    }

    private fun expectedName(key: EmojiKey, icon: Icon, namespace: String = "test"): String {
        fun hash(value: String): String = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)),
        )
        val base = "${namespace}_${key.discordName}"
        return "${base}_${hash(icon.encoding).take(12)}"
    }

    private fun image(changed: Boolean = false): Icon {
        val bytes = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Wl6nS8AAAAASUVORK5CYII=",
        )
        return Icon.from(if (changed) bytes + byteArrayOf(1) else bytes, Icon.IconType.PNG)
    }
}
