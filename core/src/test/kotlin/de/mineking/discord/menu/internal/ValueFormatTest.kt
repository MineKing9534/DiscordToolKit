@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package de.mineking.discord.menu.internal

import kotlinx.serialization.Contextual
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.cbor.ByteString
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ValueFormatTest {
    @Serializable
    private enum class Choice {
        @SerialName("stable-name")
        FIRST,
        SECOND,

        @SerialName("é")
        UNICODE,
    }

    @Serializable
    private enum class Reordered {
        SECOND,

        @SerialName("stable-name")
        RENAMED,

        @SerialName("é")
        UNICODE,
    }

    @Serializable
    private enum class CheckVector {
        @SerialName("123456789")
        VALUE,
    }

    @Serializable
    private enum class Collision {
        @SerialName("entry93")
        FIRST,

        @SerialName("entry220")
        SECOND,
        SAFE,
    }

    @Serializable
    @JvmInline
    private value class Wrapped(val choice: Choice)

    // Keep sealed-class coverage distinct from the sealed-interface fixtures below.
    @Suppress("AbstractClassCanBeInterface")
    @Serializable
    private sealed class Parent {
        @Serializable
        data class Child(val choice: Choice, val wrapped: Wrapped) : Parent()
    }

    @Serializable
    private data class Nested(
        val direct: Choice,
        val nullable: Choice?,
        val absent: Choice?,
        val list: List<List<Choice?>>,
        val set: Set<Choice>,
        val map: Map<Choice, List<Choice?>>,
        val wrapped: Wrapped,
        val nullableWrapped: Wrapped?,
        val absentWrapped: Wrapped?,
        val parent: Parent,
        @Contextual val contextual: Choice,
    )

    @Serializable
    private data class Bytes(
        val ordinary: ByteArray,
        @ByteString val byteString: ByteArray,
    )

    @Serializable
    private sealed interface Token {
        @Serializable
        @SerialName("123456789")
        data class Text(val value: String) : Token

        @Serializable
        @SerialName("enum-token")
        enum class Flag : Token { ON, OFF }

        @Serializable
        @SerialName("empty")
        data object Empty : Token

        @Serializable
        @SerialName("branch")
        data class Branch(val children: List<Token?>, val byName: Map<String, Token?>) : Token
    }

    @Serializable
    private sealed interface RenamedToken {
        @Serializable
        @SerialName("123456789")
        data class Renamed(val value: String) : RenamedToken
    }

    @Serializable
    private sealed interface CollidingToken {
        @Serializable
        @SerialName("entry93")
        data object First : CollidingToken

        @Serializable
        @SerialName("entry220")
        data object Second : CollidingToken

        @Serializable
        @SerialName("safe")
        data object Safe : CollidingToken
    }

    @Serializable
    private sealed interface ExtensibleToken {
        @Serializable
        @SerialName("shared-name")
        data class BuiltIn(val value: String) : ExtensibleToken

        // An abstract serializable class supplies the open polymorphic serializer used by this test.
        @Suppress("AbstractClassCanBeInterface")
        @Serializable
        abstract class Extension : ExtensibleToken
    }

    @Serializable
    @SerialName("shared-name")
    private data class ModuleExtension(val value: String) : ExtensibleToken.Extension()

    private interface OpenToken

    @Serializable
    @SerialName("123456789")
    private data class OpenText(val value: String) : OpenToken

    @Serializable
    @SerialName("entry93")
    private data object OpenFirst : OpenToken

    @Serializable
    @SerialName("entry220")
    private data object OpenSecond : OpenToken

    @Test
    fun `sealed discriminator uses hash check vector and stable serialized name without hashing strings`() {
        val value = Token.Text("123456789")
        val bytes = valueFormat.encodeToByteArray(Token.serializer(), value)
        assertContentEquals(byteArrayOf(0x42, 0x29, 0xb1.toByte()), bytes.copyOfRange(1, 4))
        assertTrue(bytes.toString(Charsets.UTF_8).contains("123456789")) // payload string survives
        assertContentEquals(bytes, valueFormat.encodeToByteArray(RenamedToken.serializer(), RenamedToken.Renamed(value.value)))
        assertEquals(RenamedToken.Renamed(value.value), valueFormat.decodeFromByteArray(RenamedToken.serializer(), bytes))
        assertEquals(value, valueFormat.decodeFromByteArray(Token.serializer(), bytes))
    }

    @Test
    fun `sealed nesting collections nullable and enum subtype payload roundtrip`() {
        val value = Token.Branch(
            listOf(Token.Text("text"), null, Token.Flag.ON, Token.Empty, Token.Branch(emptyList(), emptyMap())),
            mapOf("enum-token" to Token.Flag.OFF, "null" to null),
        )
        val serializer = ListSerializer(Token.serializer().nullable)
        val values = listOf(value, null, Token.Flag.ON)
        // Array framing plus two three-byte hashes: discriminator and enum payload.
        assertEquals(8, valueFormat.encodeToByteArray(Token.serializer(), Token.Flag.ON).size)
        val bytes = valueFormat.encodeToByteArray(serializer, values)
        assertEquals(values, valueFormat.decodeFromByteArray(serializer, bytes))
        val nullable = Token.serializer().nullable
        assertContentEquals(byteArrayOf(0xf6.toByte()), valueFormat.encodeToByteArray(nullable, null))
        assertEquals(null, valueFormat.decodeFromByteArray(nullable, byteArrayOf(0xf6.toByte())))
        assertEquals(value, valueFormat.decodeFromByteArray(nullable, valueFormat.encodeToByteArray(nullable, value)))
    }

    @Test
    fun `sealed collisions reject even a noncolliding subtype on encode and decode`() {
        val error = assertFailsWith<SerializationException> {
            valueFormat.encodeToByteArray(CollidingToken.serializer(), CollidingToken.Safe)
        }
        assertTrue(error.message.orEmpty().contains("entry93"))
        assertTrue(error.message.orEmpty().contains("entry220"))
        val valid = valueFormat.encodeToByteArray(Token.serializer(), Token.Text("payload"))
        assertFailsWith<SerializationException> { valueFormat.decodeFromByteArray(CollidingToken.serializer(), valid) }
    }

    @Test
    fun `unknown malformed and legacy polymorphic discriminators are rejected`() {
        val bytes = valueFormat.encodeToByteArray(Token.serializer(), Token.Text("payload"))
        val unknown = bytes.copyOf().also {
            it[2] = 0
            it[3] = 0
        }
        val error = assertFailsWith<SerializationException> { valueFormat.decodeFromByteArray(Token.serializer(), unknown) }
        assertTrue(error.message.orEmpty().contains("Unknown polymorphic hash 0"))
        for (token in listOf(byteArrayOf(0x40), byteArrayOf(0x41, 0), byteArrayOf(0x43, 0, 0, 0))) {
            val malformed = bytes.copyOfRange(0, 1) + token + bytes.copyOfRange(4, bytes.size)
            assertFailsWith<SerializationException> { valueFormat.decodeFromByteArray(Token.serializer(), malformed) }
        }
        assertFailsWith<SerializationException> {
            valueFormat.decodeFromByteArray(Token.serializer(), Cbor.encodeToByteArray(Token.serializer(), Token.Text("payload")))
        }
    }

    @Test
    fun `sealed module fallback cannot impersonate a built in serialized name`() {
        val format = createValueFormat(
            Cbor {
                serializersModule = SerializersModule {
                    polymorphic(ExtensibleToken::class) {
                        subclass(ModuleExtension::class)
                    }
                }
            },
        )
        val builtIn = ExtensibleToken.BuiltIn("payload")
        val bytes = format.encodeToByteArray(ExtensibleToken.serializer(), builtIn)
        assertEquals(builtIn, format.decodeFromByteArray(ExtensibleToken.serializer(), bytes))
        val error = assertFailsWith<SerializationException> {
            format.encodeToByteArray(ExtensibleToken.serializer(), ModuleExtension("payload"))
        }
        assertTrue(error.message.orEmpty().contains("Unsupported module-provided sealed subtype"))
    }

    @Test
    fun `registered open subtypes use the same hash including nested nullable values`() {
        var defaultInvoked = false
        val format = createValueFormat(
            Cbor {
                encodeDefaults = true
                serializersModule = SerializersModule {
                    polymorphic(OpenToken::class) {
                        subclass(OpenText::class)
                        defaultDeserializer {
                            defaultInvoked = true
                            OpenText.serializer()
                        }
                    }
                }
            },
        )
        val serializer = PolymorphicSerializer(OpenToken::class)
        val value = OpenText("payload")
        val bytes = format.encodeToByteArray(serializer, value)
        assertContentEquals(valueFormat.encodeToByteArray(Token.serializer(), Token.Text("payload")), bytes)
        assertEquals(value, format.decodeFromByteArray(serializer, bytes))
        val listSerializer = ListSerializer(serializer.nullable)
        val values = listOf(null, value)
        assertEquals(values, format.decodeFromByteArray(listSerializer, format.encodeToByteArray(listSerializer, values)))
        val unknown = bytes.copyOf().also {
            it[2] = 0
            it[3] = 0
        }
        assertFailsWith<SerializationException> { format.decodeFromByteArray(serializer, unknown) }
        assertTrue(!defaultInvoked, "Unknown hashes must not fall back to default providers")
        val colliding = createValueFormat(
            Cbor {
                serializersModule = SerializersModule {
                    polymorphic(OpenToken::class) {
                        subclass(OpenText::class)
                        subclass(OpenFirst::class)
                        subclass(OpenSecond::class)
                    }
                }
            },
        )
        assertFailsWith<SerializationException> { colliding.encodeToByteArray(serializer, value) }
        assertFailsWith<SerializationException> { colliding.decodeFromByteArray(serializer, bytes) }
    }

    @Test
    fun `ordinary strings and nonpolymorphic data retain standard CBOR`() {
        val value = Token.Text("123456789")
        assertContentEquals(
            Cbor { encodeDefaults = true }.encodeToByteArray(Token.Text.serializer(), value),
            valueFormat.encodeToByteArray(Token.Text.serializer(), value),
        )
    }

    @Test
    fun `root enum uses two big endian hash bytes plus one CBOR header`() {
        // Standard CRC-16/CCITT-FALSE check vector fixes the algorithm independently of implementation.
        assertContentEquals(
            byteArrayOf(0x42, 0x29, 0xb1.toByte()),
            valueFormat.encodeToByteArray(CheckVector.serializer(), CheckVector.VALUE),
        )
        for (value in Choice.entries) {
            val bytes = valueFormat.encodeToByteArray(Choice.serializer(), value)
            assertEquals(3, bytes.size)
            assertEquals(0x42, bytes[0].toInt())
            assertEquals(value, valueFormat.decodeFromByteArray(Choice.serializer(), bytes))
        }
        assertContentEquals(
            byteArrayOf(0x42, 0x7a, 0xcb.toByte()),
            valueFormat.encodeToByteArray(Choice.serializer(), Choice.UNICODE),
        )
    }

    @Test
    fun `serialized names survive source renames and declaration reorder`() {
        for ((before, after) in listOf(
            Choice.FIRST to Reordered.RENAMED,
            Choice.SECOND to Reordered.SECOND,
            Choice.UNICODE to Reordered.UNICODE,
        )) {
            val bytes = valueFormat.encodeToByteArray(Choice.serializer(), before)
            assertContentEquals(bytes, valueFormat.encodeToByteArray(Reordered.serializer(), after))
            assertEquals(after, valueFormat.decodeFromByteArray(Reordered.serializer(), bytes))
        }
    }

    @Test
    fun `nested collections nullable inline contextual and sealed polymorphic enums roundtrip`() {
        val value = Nested(
            Choice.FIRST, Choice.SECOND, null,
            listOf(listOf(Choice.FIRST, null), emptyList(), listOf(Choice.UNICODE)),
            setOf(Choice.FIRST, Choice.SECOND),
            mapOf(Choice.FIRST to listOf(null, Choice.SECOND)),
            Wrapped(Choice.SECOND), Wrapped(Choice.FIRST), null,
            Parent.Child(Choice.UNICODE, Wrapped(Choice.FIRST)), Choice.FIRST,
        )
        val bytes = valueFormat.encodeToByteArray(Nested.serializer(), value)
        assertEquals(value, valueFormat.decodeFromByteArray(Nested.serializer(), bytes))
        assertTrue(!bytes.toString(Charsets.UTF_8).contains("stable-name"))
        assertTrue(!bytes.toString(Charsets.UTF_8).contains("SECOND"))
    }

    @Test
    fun `root collections nullable and inline enum paths use the same hash`() {
        val listSerializer = ListSerializer(Choice.serializer().nullable)
        val list = listOf(Choice.FIRST, null, Choice.SECOND)
        val bytes = valueFormat.encodeToByteArray(listSerializer, list)
        assertEquals(list, valueFormat.decodeFromByteArray(listSerializer, bytes))
        // CBOR indefinite array, two three-byte hashes, null, break.
        assertEquals(9, bytes.size)

        val setSerializer = SetSerializer(Choice.serializer())
        val set = setOf(Choice.FIRST, Choice.UNICODE)
        assertEquals(set, valueFormat.decodeFromByteArray(setSerializer, valueFormat.encodeToByteArray(setSerializer, set)))
        val mapSerializer = MapSerializer(Choice.serializer(), Choice.serializer().nullable)
        val map = mapOf(Choice.FIRST to null, Choice.SECOND to Choice.UNICODE)
        assertEquals(map, valueFormat.decodeFromByteArray(mapSerializer, valueFormat.encodeToByteArray(mapSerializer, map)))

        val nullable = Choice.serializer().nullable
        assertContentEquals(byteArrayOf(0xf6.toByte()), valueFormat.encodeToByteArray(nullable, null))
        assertEquals(null, valueFormat.decodeFromByteArray(nullable, byteArrayOf(0xf6.toByte())))
        val hash = valueFormat.encodeToByteArray(Choice.serializer(), Choice.FIRST)
        assertContentEquals(hash, valueFormat.encodeToByteArray(nullable, Choice.FIRST))
        assertEquals(Choice.FIRST, valueFormat.decodeFromByteArray(nullable, hash))
        assertContentEquals(hash, valueFormat.encodeToByteArray(Wrapped.serializer(), Wrapped(Choice.FIRST)))
        assertEquals(Wrapped(Choice.FIRST), valueFormat.decodeFromByteArray(Wrapped.serializer(), hash))
    }

    @Test
    fun `collisions reject the entire enum schema on encode and decode`() {
        val encoding = assertFailsWith<SerializationException> {
            valueFormat.encodeToByteArray(Collision.serializer(), Collision.SAFE)
        }
        assertTrue(encoding.message.orEmpty().contains("entry93"))
        assertTrue(encoding.message.orEmpty().contains("entry220"))
        assertFailsWith<SerializationException> {
            valueFormat.decodeFromByteArray(Collision.serializer(), byteArrayOf(0x42, 0x20, 0xf1.toByte()))
        }
        assertFailsWith<SerializationException> {
            valueFormat.encodeToByteArray(ListSerializer(Collision.serializer()), listOf(Collision.FIRST))
        }
    }

    @Test
    fun `unknown hashes and wrong lengths are rejected`() {
        val unknown = assertFailsWith<SerializationException> {
            valueFormat.decodeFromByteArray(Choice.serializer(), byteArrayOf(0x42, 0, 0))
        }
        assertTrue(unknown.message.orEmpty().contains("Unknown enum hash 0"))
        val listSerializer = ListSerializer(Choice.serializer())
        assertFailsWith<SerializationException> {
            // A valid CBOR list carrying an unknown enum hash must not bypass the nested decoder.
            valueFormat.decodeFromByteArray(listSerializer, byteArrayOf(0x9f.toByte(), 0x42, 0, 0, 0xff.toByte()))
        }
        for (bytes in listOf(byteArrayOf(0x40), byteArrayOf(0x41, 0), byteArrayOf(0x43, 0, 0, 0))) {
            assertFailsWith<SerializationException> { valueFormat.decodeFromByteArray(Choice.serializer(), bytes) }
        }
        assertFailsWith<SerializationException> {
            valueFormat.decodeFromByteArray(Choice.serializer(), byteArrayOf(0x42, 0))
        }
    }

    @Test
    fun `ordinary and annotated byte arrays keep their existing CBOR representation`() {
        val value = Bytes(byteArrayOf(0, 24, -1), byteArrayOf(0, 24, -1))
        val bytes = valueFormat.encodeToByteArray(Bytes.serializer(), value)
        assertContentEquals(Cbor { encodeDefaults = true }.encodeToByteArray(Bytes.serializer(), value), bytes)
        val decoded = valueFormat.decodeFromByteArray(Bytes.serializer(), bytes)
        assertContentEquals(value.ordinary, decoded.ordinary)
        assertContentEquals(value.byteString, decoded.byteString)
    }

    @Test
    fun `legacy enum strings are rejected with the new snapshot protocol`() {
        val bytes = Cbor.encodeToByteArray(Choice.serializer(), Choice.FIRST)
        assertFailsWith<SerializationException> { valueFormat.decodeFromByteArray(Choice.serializer(), bytes) }
        assertEquals(5, SnapshotProtocolVersion)
    }
}
