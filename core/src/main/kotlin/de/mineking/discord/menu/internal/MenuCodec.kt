package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.runtime.InvalidMenuState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

internal data class MenuSnapshot(
    val menuId: String,
    val state: Map<Int, ByteArray>,
    val arguments: Map<Int, ByteArray> = emptyMap(),
    val parents: List<ParentSnapshot> = emptyList(),
)

internal data class ParentSnapshot(val menuId: String, val state: Map<Int, ByteArray>)

internal data class ModalSnapshot(val snapshot: MenuSnapshot, val defer: Defer, val fieldCount: Int)

/** Bounded snapshots packed into unused custom-ID space. State is neither signed nor encrypted. */
internal class MenuCodec {
    fun isMenuComponent(customId: String): Boolean = customId.startsWith(ComponentIdPrefix)
    fun isMenuModal(customId: String): Boolean = customId.startsWith(ModalIdPrefix)

    internal fun route(uniqueId: Int): ComponentRoute = decodeComponentRoute(uniqueId)

    /** Serializes a snapshot without component allocation or routing validation. */
    internal fun encode(snapshot: MenuSnapshot): String = WireEncoding.encode(pack(snapshot))

    internal fun decode(components: List<ComponentId>): MenuSnapshot = guarded {
        if (components.isEmpty()) throw InvalidMenuState("Missing state fragments")
        // Read only the complete first symbol: this fragment need not end on a padding boundary.
        components.firstOrNull { isMenuComponent(it.customId) }?.let {
            validateProtocolVersion(byteArrayOf(WireEncoding.readHeaderByte(it.customId.substring(ComponentIdPrefix.length)).toByte()))
        }
        validateCarrierIds(components.map { it.customId })
        val routes = components.map { route(it.uniqueId) }
        validateComponentRoutes(routes)
        val ordered = components.sortedBy { route(it.uniqueId).index }
        val first = ordered.first()
        if (!isMenuComponent(first.customId)) throw InvalidMenuState("Missing message envelope")
        // Check the version before interpreting any remaining carriers.
        val header = first.customId.substring(ComponentIdPrefix.length)
        validateProtocolVersion(byteArrayOf(WireEncoding.readHeaderByte(header).toByte()))
        val payload = WireEncoding.decode(
            ordered.mapIndexed { index, component ->
                carrierFragment(if (index == 0) header else component.customId)
            }.joinToString(""),
        )
        unpack(payload).also { validateReceivedArguments(it, routes) }
    }

    /** The submission-wide deferral policy lives in the header. */
    internal fun encodeModal(snapshot: MenuSnapshot, defer: Defer): String {
        val packed = pack(snapshot)
        // Version, compression + defer (bits 1..2), body.
        packed[1] = (packed[1].toInt() or (defer.code shl 1)).toByte()
        return WireEncoding.encode(packed)
    }

    internal fun decodeModal(id: String, fieldIds: List<ComponentId> = emptyList()): ModalSnapshot = guarded {
        if (!isMenuModal(id) || id.length > 100) throw InvalidMenuState("Invalid modal identifier")
        val first = id.substring(ModalIdPrefix.length)
        // Validate version before numeric routes, flags or decompression.
        validateProtocolVersion(byteArrayOf(WireEncoding.readHeaderByte(first).toByte()))
        validateCarrierIds(listOf(id) + fieldIds.map { it.customId })
        val routes = fieldIds.map { route(it.uniqueId) }
        validateComponentRoutes(routes, modal = true)
        val ordered = fieldIds.sortedBy { route(it.uniqueId).index }
        val bytes = WireEncoding.decode(
            carrierFragment(first) + ordered.joinToString("") { carrierFragment(it.customId) },
        )
        validateProtocolVersion(bytes)
        if (bytes.size < 3) throw InvalidMenuState("Incomplete modal snapshot")
        val flags = bytes[1].toInt() and 255
        if (flags and 248 != 0) throw InvalidMenuState("Invalid modal snapshot flags")
        bytes[1] = (flags and 1).toByte()
        val snapshot = unpack(bytes)
        validateReceivedArguments(snapshot, routes)
        ModalSnapshot(snapshot, decodeDefer((flags ushr 1) and 3), fieldIds.size)
    }

    private fun pack(snapshot: MenuSnapshot): ByteArray {
        val raw = writeSnapshot(snapshot)
        if (raw.size > MaxDecodedBytes) throw InvalidMenuState("Uncompressed menu state exceeds $MaxDecodedBytes bytes")
        val compressed = ByteArrayOutputStream().also { output ->
            val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
            try {
                DeflaterOutputStream(output, deflater).use { it.write(raw) }
            } finally {
                deflater.end()
            }
        }.toByteArray()
        return if (compressed.size < raw.size) {
            byteArrayOf(SnapshotProtocolVersion.toByte(), 1) + compressed
        } else {
            byteArrayOf(SnapshotProtocolVersion.toByte(), 0) + raw
        }
    }

    private fun unpack(payload: ByteArray): MenuSnapshot {
        validateProtocolVersion(payload)
        if (payload.size < 3) throw InvalidMenuState("Incomplete state snapshot")
        val body = payload.copyOfRange(2, payload.size)
        val raw = when (payload[1].toInt()) {
            0 -> body

            1 -> inflateSnapshot(body)

            else -> throw InvalidMenuState("Unknown state compression format")
        }
        if (raw.size > MaxDecodedBytes) throw InvalidMenuState("Decoded menu state is too large")
        return readSnapshot(raw)
    }

    private fun inflateSnapshot(body: ByteArray): ByteArray {
        val inflater = Inflater(true)
        try {
            val input = ByteArrayInputStream(body)
            return InflaterInputStream(input, inflater).use { stream ->
                val decoded = stream.readNBytes(MaxDecodedBytes + 1)
                if (decoded.size <= MaxDecodedBytes &&
                    (!inflater.finished() || inflater.remaining != 0 || input.available() != 0)
                ) {
                    throw InvalidMenuState("Unexpected compressed snapshot data")
                }
                decoded
            }
        } finally {
            inflater.end()
        }
    }

    private fun writeSnapshot(snapshot: MenuSnapshot): ByteArray = ByteArrayOutputStream().also { buffer ->
        val ancestors = parentIds(snapshot.menuId)
        require(snapshot.parents.map { it.menuId } == ancestors) { "Invalid parent snapshot hierarchy" }
        val keys = mutableSetOf<Int>()
        DataOutputStream(buffer).use { out ->
            out.writeText(snapshot.menuId)
            out.writeVarInt(snapshot.arguments.size)
            snapshot.arguments.toSortedMap().forEach { (component, binding) ->
                out.writeVarInt(component)
                out.writeVarInt(binding.size)
                out.write(binding)
            }
            snapshot.parents.forEach { out.writeState(it.state, keys) }
            out.writeState(snapshot.state, keys)
        }
    }.toByteArray()

    private fun readSnapshot(bytes: ByteArray): MenuSnapshot = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
        val id = input.readText()
        val bindingCount = input.readVarInt()
        if (bindingCount > 1024) throw InvalidMenuState("Too many action parameter bindings")
        val arguments = linkedMapOf<Int, ByteArray>()
        repeat(bindingCount) {
            val component = input.readVarInt()
            if (arguments.put(component, input.readBinding()) != null) {
                throw InvalidMenuState("Duplicate action parameter binding")
            }
        }
        val keys = mutableSetOf<Int>()
        val parents = parentIds(id).map { ParentSnapshot(it, input.readState(keys)) }
        val values = input.readState(keys)
        if (input.available() != 0) throw InvalidMenuState("Unexpected snapshot data")
        MenuSnapshot(id, values, arguments, parents)
    }

    private fun DataInputStream.readBinding(): ByteArray {
        val length = readVarInt()
        if (length > available()) throw InvalidMenuState("Invalid action parameter length")
        return readNBytes(length)
    }

    private fun parentIds(id: String): List<String> {
        val parents = id.indices.filter { id[it] == '/' }.map { id.substring(0, it) }
        require(parents.size <= 1024) { "Too many nested menu levels" }
        return parents
    }

    private fun DataOutputStream.writeState(state: Map<Int, ByteArray>, keys: MutableSet<Int>) {
        writeVarInt(state.size)
        state.toSortedMap().forEach { (key, value) ->
            require(keys.add(key)) { "Duplicate state key" }
            require(keys.size <= 1024) { "Too many state keys" }
            writeInt(key)
            writeVarInt(value.size)
            write(value)
        }
    }

    private fun DataInputStream.readState(keys: MutableSet<Int>): Map<Int, ByteArray> {
        val count = readVarInt()
        if (count > 1024 - keys.size) throw InvalidMenuState("Too many state keys")
        return buildMap {
            repeat(count) {
                val key = readInt()
                if (!keys.add(key)) throw InvalidMenuState("Duplicate state key")
                val length = readVarInt()
                if (length > available()) throw InvalidMenuState("Invalid state value length")
                put(key, readNBytes(length))
            }
        }
    }

    private fun validateReceivedArguments(snapshot: MenuSnapshot, routes: List<ComponentRoute>) {
        // Missing carriers may still have parameter bindings in the complete snapshot.
        val inert = routes.filter { it.actionHash == 0 }.map { it.index }.toSet()
        validateActionBindings(snapshot.arguments, (1..MaxComponentCount).toSet() - inert)
    }

    private fun DataOutputStream.writeVarInt(value: Int) {
        require(value >= 0) { "Negative snapshot integer" }
        var remaining = value
        while (remaining >= 128) {
            writeByte((remaining and 127) or 128)
            remaining = remaining ushr 7
        }
        writeByte(remaining)
    }

    private fun DataInputStream.readVarInt(): Int {
        var result = 0
        for (shift in 0..28 step 7) {
            val byte = readUnsignedByte()
            if (shift == 28 && byte > 7) throw InvalidMenuState("Snapshot integer is too large")
            result = result or ((byte and 127) shl shift)
            if (byte and 128 == 0) return result
        }
        throw InvalidMenuState("Invalid snapshot integer")
    }

    private fun DataOutputStream.writeText(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeVarInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.readText(): String {
        val length = readVarInt()
        if (length > available()) throw InvalidMenuState("Invalid snapshot string length")
        return String(readNBytes(length), Charsets.UTF_8)
    }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: InvalidMenuState) {
        throw e
    } catch (e: Exception) {
        throw InvalidMenuState("Malformed menu state", e)
    }

    private companion object {
        const val MaxDecodedBytes = 65_536
    }
}
