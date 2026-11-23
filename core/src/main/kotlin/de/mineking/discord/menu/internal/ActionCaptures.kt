@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package de.mineking.discord.menu.internal

import de.mineking.discord.menu.ActionDefinition
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.runtime.InvalidMenuState
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.reflect.KType

internal class CaptureCodec(val type: KType, codec: () -> KSerializer<*>) {
    @Suppress("UNCHECKED_CAST")
    private val serializer by lazy { codec() as KSerializer<Any?> }
    fun encode(value: Any?): ByteArray = valueFormat.encodeToByteArray(serializer, value)
    fun decode(bytes: ByteArray): Any? = valueFormat.decodeFromByteArray(serializer, bytes)
}

/** Private wire attachment; unlike Action it is not a public declaration API. */
internal class ComponentAction(val definition: ActionDefinition?, captures: List<ByteArray>) {
    val key get() = definition?.key ?: "<none>"
    val defer get() = definition?.defer ?: Defer.Edit
    val hash get() = definition?.hash ?: 0
    val binding = captures.takeIf { it.isNotEmpty() }?.let(::packCaptures)
    val isGlobal: Boolean get() = definition?.owner is ActionOwner.Global
}

private fun packCaptures(captures: List<ByteArray>): ByteArray = ByteArrayOutputStream().also { buffer ->
    DataOutputStream(buffer).use { output ->
        captures.forEachIndexed { index, bytes ->
            if (index != captures.lastIndex) output.writeCaptureLength(bytes.size)
            output.write(bytes)
        }
    }
}.toByteArray()

internal fun decodeCaptures(key: String, codecs: List<CaptureCodec>, payload: ByteArray?): List<Any?> = try {
    if (codecs.isEmpty()) {
        if (payload != null) throw InvalidMenuState("Unexpected parameter for action '$key'")
        emptyList()
    } else {
        val bytes = payload ?: throw InvalidMenuState("Missing parameter for action '$key'")
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            codecs.mapIndexed { index, codec ->
                val length = if (index == codecs.lastIndex) input.available() else input.readCaptureLength()
                if (length < 0 || length > input.available()) throw InvalidMenuState("Invalid capture length for action '$key'")
                codec.decode(input.readNBytes(length))
            }
        }
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: InvalidMenuState) {
    throw error
} catch (error: Exception) {
    throw InvalidMenuState("Cannot decode parameter for action '$key'; check the parameter schema or recreate the menu", error)
}

private fun DataOutputStream.writeCaptureLength(length: Int) {
    var remaining = length
    while (remaining >= 128) {
        writeByte((remaining and 127) or 128)
        remaining = remaining ushr 7
    }
    writeByte(remaining)
}

private fun DataInputStream.readCaptureLength(): Int {
    var value = 0
    for (shift in 0..28 step 7) {
        val byte = readUnsignedByte()
        if (shift == 28 && byte > 7) throw InvalidMenuState("Capture length is too large")
        value = value or ((byte and 127) shl shift)
        if (byte and 128 == 0) return value
    }
    throw InvalidMenuState("Invalid capture length")
}
