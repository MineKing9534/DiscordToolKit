@file:OptIn(
    kotlinx.serialization.ExperimentalSerializationApi::class,
    kotlinx.serialization.SealedSerializationApi::class,
)

package de.mineking.discord.menu.internal

import kotlinx.serialization.BinaryFormat
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.cbor.ByteString
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.cbor.CborDecoder
import kotlinx.serialization.cbor.CborEncoder
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.getPolymorphicDescriptors
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.CompositeEncoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.modules.SerializersModule

/** Shared value representation for persistent state and bound action parameters. */
internal val valueFormat: BinaryFormat = createValueFormat(Cbor { encodeDefaults = true })

internal fun createValueFormat(cbor: Cbor): BinaryFormat = object : BinaryFormat {
    override val serializersModule get() = cbor.serializersModule

    override fun <T> encodeToByteArray(serializer: SerializationStrategy<T>, value: T): ByteArray =
        cbor.encodeToByteArray(EnumEncodingStrategy(serializer), value)

    override fun <T> decodeFromByteArray(deserializer: DeserializationStrategy<T>, bytes: ByteArray): T =
        cbor.decodeFromByteArray(EnumDecodingStrategy(deserializer), bytes)
}

// Inline ByteString keeps the hash at exactly two payload bytes (three bytes including CBOR's 0x42 header),
// without changing the representation of ordinary application ByteArrays.
@JvmInline
@Serializable
private value class EnumHash(@ByteString val bytes: ByteArray)

private fun hashBytes(hash: Int): EnumHash = EnumHash(byteArrayOf((hash ushr 8).toByte(), hash.toByte()))

// Only element 0 of a polymorphic structure is a type token. Ordinary string values are untouched.
private fun SerialDescriptor.isSubtypeName(index: Int): Boolean = kind is PolymorphicKind && index == 0

private fun SerialDescriptor.subtypeHashes(module: SerializersModule): Map<Int, String> {
    val names = mutableSetOf<String>()
    if (kind == PolymorphicKind.SEALED) {
        val subtypes = getElementDescriptor(1)
        repeat(subtypes.elementsCount) { names += subtypes.getElementName(it) }
    }
    names += module.getPolymorphicDescriptors(this).map { it.serialName }
    val hashes = mutableMapOf<Int, String>()
    for (name in names) {
        val hash = enumNameHash(name)
        val previous = hashes.put(hash, name)
        if (previous != null) {
            throw SerializationException(
                "Polymorphic hash collision in $serialName: '$previous' and '$name' both hash to $hash",
            )
        }
    }
    return hashes
}

/** CRC-16/CCITT-FALSE: UTF-8, polynomial 0x1021, initial 0xffff, no reflection or final XOR. */
private fun enumNameHash(name: String): Int {
    var crc = 0xffff
    for (byte in name.encodeToByteArray()) {
        crc = crc xor ((byte.toInt() and 0xff) shl 8)
        repeat(8) {
            crc = ((crc shl 1) xor if (crc and 0x8000 != 0) 0x1021 else 0) and 0xffff
        }
    }
    return crc
}

// Validate every name, not only the selected constant: ambiguous enum schemas must never reach the wire.
private fun SerialDescriptor.enumHashes(): List<Int> {
    val hashes = (0 until elementsCount).map { enumNameHash(getElementName(it)) }
    val seen = mutableMapOf<Int, Int>()
    hashes.forEachIndexed { index, hash ->
        val previous = seen.put(hash, index)
        if (previous != null) {
            throw SerializationException(
                "Enum hash collision in $serialName: '${getElementName(previous)}' and " +
                    "'${getElementName(index)}' both hash to $hash",
            )
        }
    }
    return hashes
}

// Preserve the original descriptor (including CBOR annotations and ByteArray optimizations). Wrap each
// strategy at the composite boundary too: generated serializers and collections bypass Encoder's
// encodeSerializableValue when they call encodeSerializableElement directly. The composite wrappers
// also translate polymorphic type tokens; enum payloads still pass through the recursive wrappers.
private class EnumEncodingStrategy<T>(private val delegate: SerializationStrategy<T>) : SerializationStrategy<T> by delegate {
    override fun serialize(encoder: Encoder, value: T) = delegate.serialize(EnumEncoder(encoder), value)
}

private class EnumDecodingStrategy<T>(private val delegate: DeserializationStrategy<T>) : DeserializationStrategy<T> by delegate {
    override fun deserialize(decoder: Decoder): T = delegate.deserialize(EnumDecoder(decoder))
}

private class EnumEncoder(private val delegate: Encoder) : Encoder by delegate, CborEncoder {
    override val cbor get() = (delegate as CborEncoder).cbor

    override fun encodeEnum(enumDescriptor: SerialDescriptor, index: Int) {
        val hash = enumDescriptor.enumHashes()[index]
        delegate.encodeSerializableValue(EnumHash.serializer(), hashBytes(hash))
    }

    override fun beginStructure(descriptor: SerialDescriptor): CompositeEncoder =
        EnumCompositeEncoder(delegate.beginStructure(descriptor))

    override fun beginCollection(descriptor: SerialDescriptor, collectionSize: Int): CompositeEncoder =
        EnumCompositeEncoder(delegate.beginCollection(descriptor, collectionSize))

    override fun encodeInline(descriptor: SerialDescriptor): Encoder = EnumEncoder(delegate.encodeInline(descriptor))

    override fun <T> encodeSerializableValue(serializer: SerializationStrategy<T>, value: T) =
        delegate.encodeSerializableValue(EnumEncodingStrategy(serializer), value)

    override fun <T : Any> encodeNullableSerializableValue(serializer: SerializationStrategy<T>, value: T?) =
        delegate.encodeNullableSerializableValue(EnumEncodingStrategy(serializer), value)
}

private class EnumCompositeEncoder(private val delegate: CompositeEncoder) : CompositeEncoder by delegate {
    override fun encodeStringElement(descriptor: SerialDescriptor, index: Int, value: String) {
        if (!descriptor.isSubtypeName(index)) {
            delegate.encodeStringElement(descriptor, index, value)
            return
        }
        val hashes = descriptor.subtypeHashes(serializersModule)
        val hash = enumNameHash(value)
        // Default providers cannot be enumerated or safely resolved from a hash. Require registration.
        if (hashes[hash] != value) {
            throw SerializationException("Unknown polymorphic subtype '$value' for ${descriptor.serialName}")
        }
        delegate.encodeSerializableElement(descriptor, index, EnumHash.serializer(), hashBytes(hash))
    }

    override fun <T> encodeSerializableElement(
        descriptor: SerialDescriptor,
        index: Int,
        serializer: SerializationStrategy<T>,
        value: T,
    ) {
        if (descriptor.kind == PolymorphicKind.SEALED && index == 1) {
            val subtypes = descriptor.getElementDescriptor(1)
            val known = (0 until subtypes.elementsCount).any {
                subtypes.getElementDescriptor(it) === serializer.descriptor
            }
            // A module fallback may reuse a known name but describe a different concrete type.
            // Only descriptor-enumerated sealed serializers can be decoded unambiguously here.
            if (!known) {
                throw SerializationException("Unsupported module-provided sealed subtype '${serializer.descriptor.serialName}' for ${descriptor.serialName}")
            }
        }
        delegate.encodeSerializableElement(descriptor, index, EnumEncodingStrategy(serializer), value)
    }

    override fun <T : Any> encodeNullableSerializableElement(
        descriptor: SerialDescriptor,
        index: Int,
        serializer: SerializationStrategy<T>,
        value: T?,
    ) = delegate.encodeNullableSerializableElement(descriptor, index, EnumEncodingStrategy(serializer), value)

    override fun encodeInlineElement(descriptor: SerialDescriptor, index: Int): Encoder =
        EnumEncoder(delegate.encodeInlineElement(descriptor, index))
}

private class EnumDecoder(private val delegate: Decoder) : Decoder by delegate, CborDecoder {
    override val cbor get() = (delegate as CborDecoder).cbor

    override fun decodeEnum(enumDescriptor: SerialDescriptor): Int {
        val hashes = enumDescriptor.enumHashes()
        val bytes = delegate.decodeSerializableValue(EnumHash.serializer()).bytes
        if (bytes.size != 2) throw SerializationException("Expected two-byte enum hash for ${enumDescriptor.serialName}")
        val hash = ((bytes[0].toInt() and 0xff) shl 8) or (bytes[1].toInt() and 0xff)
        val index = hashes.indexOf(hash)
        if (index == -1) throw SerializationException("Unknown enum hash $hash for ${enumDescriptor.serialName}")
        return index
    }

    override fun beginStructure(descriptor: SerialDescriptor): CompositeDecoder =
        EnumCompositeDecoder(delegate.beginStructure(descriptor))

    override fun decodeInline(descriptor: SerialDescriptor): Decoder = EnumDecoder(delegate.decodeInline(descriptor))

    override fun <T> decodeSerializableValue(deserializer: DeserializationStrategy<T>): T =
        delegate.decodeSerializableValue(EnumDecodingStrategy(deserializer))

    override fun <T : Any> decodeNullableSerializableValue(deserializer: DeserializationStrategy<T?>): T? =
        delegate.decodeNullableSerializableValue(EnumDecodingStrategy(deserializer))
}

private class EnumCompositeDecoder(private val delegate: CompositeDecoder) : CompositeDecoder by delegate {
    override fun decodeStringElement(descriptor: SerialDescriptor, index: Int): String {
        if (!descriptor.isSubtypeName(index)) return delegate.decodeStringElement(descriptor, index)
        val hashes = descriptor.subtypeHashes(serializersModule)
        val bytes = delegate.decodeSerializableElement(descriptor, index, EnumHash.serializer()).bytes
        if (bytes.size != 2) {
            throw SerializationException("Expected two-byte polymorphic hash for ${descriptor.serialName}")
        }
        val hash = ((bytes[0].toInt() and 0xff) shl 8) or (bytes[1].toInt() and 0xff)
        return hashes[hash]
            ?: throw SerializationException("Unknown polymorphic hash $hash for ${descriptor.serialName}")
    }

    override fun <T> decodeSerializableElement(
        descriptor: SerialDescriptor,
        index: Int,
        deserializer: DeserializationStrategy<T>,
        previousValue: T?,
    ): T = delegate.decodeSerializableElement(descriptor, index, EnumDecodingStrategy(deserializer), previousValue)

    override fun <T : Any> decodeNullableSerializableElement(
        descriptor: SerialDescriptor,
        index: Int,
        deserializer: DeserializationStrategy<T?>,
        previousValue: T?,
    ): T? = delegate.decodeNullableSerializableElement(descriptor, index, EnumDecodingStrategy(deserializer), previousValue)

    override fun decodeInlineElement(descriptor: SerialDescriptor, index: Int): Decoder =
        EnumDecoder(delegate.decodeInlineElement(descriptor, index))
}
