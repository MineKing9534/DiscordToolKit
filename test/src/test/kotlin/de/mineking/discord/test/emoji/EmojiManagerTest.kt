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
    fun `unchanged source reuses the remote fingerprint across manager restarts`() = runTest {
        val transport = Transport()
        val key = Key("counter")
        val icon = image()
        val first = manager(transport, key to icon).initialize()[key]
        assertEquals(expectedName(key, icon), first.name)
        val restored = manager(transport, key to icon).initialize()[key]
        assertSame(first, restored)
        assertEquals(listOf("create:${first.name}"), transport.operations)
    }

    @Test
    fun `changed source removes unregistered names before replacing the previous version`() = runTest {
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
    }

    @Test
    fun `a matching fingerprint also cleans up stale versions without another upload`() = runTest {
        val transport = Transport()
        val key = Key("counter")
        val icon = image()
        val matching = transport.existing(expectedName(key, icon))
        val stale = transport.existing(expectedName(key, icon).dropLast(12) + "deadbeefdead")
        assertSame(matching, manager(transport, key to icon).initialize()[key])
        assertEquals(listOf("delete:${stale.name}"), transport.operations)
        assertEquals(listOf(matching), transport.current)
    }

    @Test
    fun `logical names matching a managed fingerprint are rejected when the base is too long`() {
        val transport = Transport()
        val icon = image()
        val second = Key(expectedName(Key("counter"), icon))
        val failure = assertFailsWith<IllegalArgumentException> {
            manager(transport, second to icon)
        }
        assertTrue(failure.message.orEmpty().contains("namespace_name must be at most 19 characters"))
        assertTrue(transport.operations.isEmpty())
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
    fun `all unregistered emojis are deleted while the registered fingerprint remains`() = runTest {
        val transport = Transport()
        val icon = image()
        val active = Key("counter")
        val matching = transport.existing(expectedName(active, icon))
        val removed = transport.existing(expectedName(Key("removed"), icon))
        val longRemoved = transport.existing(expectedName(Key("r".repeat(14)), icon))
        val unrelated = transport.existing("manual_emoji")
        val unsuffixed = transport.existing("removed")
        val resolved = manager(transport, active to icon).initialize()
        assertSame(matching, resolved[active])
        assertEquals(listOf(matching), transport.current)
        assertEquals(
            listOf("delete:${removed.name}", "delete:${longRemoved.name}", "delete:${unrelated.name}", "delete:${unsuffixed.name}"),
            transport.operations,
        )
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
    fun `orphaned emojis are removed before new uploads`() = runTest {
        val transport = Transport()
        val removed = transport.existing(expectedName(Key("removed"), image()))
        val key = Key("counter")
        val resolved = manager(transport, key to image()).initialize()
        assertEquals(listOf("delete:${removed.name}", "create:${resolved[key].name}"), transport.operations)
    }

    @Test
    fun `invalid or duplicate logical names fail before synchronization`() {
        val transport = Transport()
        for (name in listOf("", "invalid-name", "a".repeat(33))) {
            assertFailsWith<IllegalArgumentException> { manager(transport, Key(name) to image()) }
        }
        val manager = manager(transport, Key("counter") to image())
        val duplicate = object : EmojiKey {
            override val discordName = "counter"
        }
        assertFailsWith<IllegalArgumentException> {
            manager.register(registrar(duplicate to image()))
        }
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
    fun `namespaces require ASCII letters digits or underscores even without emojis`() {
        val transport = Transport()
        val manager = EmojiManagerImpl(transport.jda)
        for (namespace in listOf("", " ", "has space", "invalid-name", "package.Class", "é", "name\n")) {
            val failure = assertFailsWith<IllegalArgumentException> {
                manager.register(registrar(namespace = namespace))
            }
            assertTrue(failure.message.orEmpty().contains("Invalid emoji namespace"))
        }
        manager.register(registrar(namespace = "Valid_123"))
        assertTrue(transport.operations.isEmpty())
    }

    @Test
    fun `overlong bases are rejected without truncating or hashing`() {
        val transport = Transport()
        for ((namespace, name) in listOf("test" to "a".repeat(15), "n".repeat(18) to "a")) {
            val failure = assertFailsWith<IllegalArgumentException> {
                EmojiManagerImpl(transport.jda).register(registrar(Key(name) to image(), namespace = namespace))
            }
            assertEquals(
                "Emoji base '${namespace}_$name' is too long: namespace_name must be at most 19 characters",
                failure.message,
            )
        }
        assertTrue(transport.operations.isEmpty())
    }

    @Test
    fun `underscore ambiguity in literal bases is rejected across namespaces`() {
        val transport = Transport()
        val manager = EmojiManagerImpl(transport.jda)
        manager.register(registrar(Key("b_c") to image(), namespace = "a"))
        assertFailsWith<IllegalArgumentException> {
            manager.register(registrar(Key("c") to image(), namespace = "a_b"))
        }
        assertTrue(transport.operations.isEmpty())
    }

    @Test
    fun `equal keys remain globally unique and shared namespaces reject conflicting names`() {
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
        assertFailsWith<IllegalArgumentException> {
            manager.register(registrar(namespace = " "))
        }
        assertTrue(transport.operations.isEmpty())
    }

    @Test
    fun `legacy unnamespaced fingerprints are removed during migration`() = runTest {
        val transport = Transport()
        val legacy = transport.existing("counter_deadbeefdead")
        val key = Key("counter")
        val resolved = manager(transport, key to image()).initialize()
        assertEquals(listOf("delete:${legacy.name}", "create:${resolved[key].name}"), transport.operations)
        assertEquals(listOf(resolved[key]), transport.current)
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
