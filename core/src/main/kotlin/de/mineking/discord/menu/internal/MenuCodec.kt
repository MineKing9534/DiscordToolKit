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

internal data class EncodedModalIds(val modalId: String, val fieldIds: List<ComponentId>)

/** Bounded snapshots packed into unused custom-ID space. State is neither signed nor encrypted. */
internal class MenuCodec {
    fun isMenuComponent(customId: String): Boolean = customId.startsWith(ComponentIdPrefix)
    fun isMenuModal(customId: String): Boolean = customId.startsWith(ModalIdPrefix)

    internal fun route(uniqueId: Int): ComponentRoute = decodeComponentRoute(uniqueId)

    private fun fragment(component: ComponentId): String = carrierFragment(component.customId, route(component.uniqueId).index)

    internal fun encode(snapshot: MenuSnapshot, routes: List<ComponentRoute>): List<ComponentId> {
        validateRoutes(routes)
        validateArguments(snapshot, routes.filter { it.actionHash != 0 }.map { it.index }.toSet())
        if (routes.any { it.actionHash == 0 && it.defer != Defer.Edit }) throw InvalidMenuState("Inert message controls must defer an edit")
        val packed = pack(snapshot)
        packed[1] = (packed[1].toInt() or (routes.size shl 1)).toByte()
        val encoded = WireEncoding.encode(packed)
        val ordered = routes.sortedBy { it.index }
        val ids = splitCarriers(encoded, ComponentIdPrefix, ordered.map { it.index })
        return ordered.zip(ids) { route, id -> ComponentId(route.uniqueId, id) }
    }

    internal fun decode(components: List<ComponentId>): MenuSnapshot = guarded {
        if (components.isEmpty()) throw InvalidMenuState("Missing state fragments")
        // Read only the complete first symbol: this fragment need not end on a padding boundary.
        components.firstOrNull { isMenuComponent(it.customId) }?.let {
            validateProtocolVersion(byteArrayOf(WireEncoding.readHeaderByte(it.customId.substring(ComponentIdPrefix.length)).toByte()))
        }
        validateCarrierIds(components.map { it.customId })
        val routes = components.map { route(it.uniqueId) }
        validateRoutes(routes)
        if (routes.any { it.actionHash == 0 && it.defer != Defer.Edit }) throw InvalidMenuState("Inert message controls must defer an edit")
        val ordered = components.sortedBy { route(it.uniqueId).index }
        val first = ordered.first()
        if (!isMenuComponent(first.customId)) throw InvalidMenuState("Missing message envelope")
        // Check the version before interpreting any remaining carriers.
        val header = first.customId.substring(ComponentIdPrefix.length)
        validateProtocolVersion(byteArrayOf(WireEncoding.readHeaderByte(header).toByte()))
        val payload = WireEncoding.decode(
            ordered.mapIndexed { index, component ->
                fragment(if (index == 0) component.copy(customId = header) else component)
            }.joinToString(""),
        )
        if (payload.size < 2) throw InvalidMenuState("Incomplete message envelope")
        val flags = payload[1].toInt() and 255
        if (flags and 128 != 0 || flags ushr 1 != components.size) {
            throw InvalidMenuState("Missing or excessive message carriers")
        }
        payload[1] = (flags and 1).toByte()
        unpack(payload).also {
            validateArguments(it, routes.filter { route -> route.actionHash != 0 }.map { route -> route.index }.toSet())
        }
    }

    internal fun encodeModal(snapshot: MenuSnapshot, defer: Defer): String =
        encodeModalWithInputs(snapshot, defer, emptyList()).modalId

    /** Modal routes always use None; the submission-wide policy lives only in the header. */
    internal fun encodeModalWithInputs(
        snapshot: MenuSnapshot,
        defer: Defer,
        routes: List<ComponentRoute>,
    ): EncodedModalIds {
        validateModalRoutes(routes)
        validateArguments(snapshot, routes.filter { it.actionHash != 0 }.map { it.index }.toSet())
        val packed = pack(snapshot)
        // Version, compression + defer (bits 1..2), field count (0..40), body.
        val bytes = byteArrayOf(packed[0], (packed[1].toInt() or (defer.code shl 1)).toByte(), routes.size.toByte()) +
            packed.copyOfRange(2, packed.size)
        val payload = WireEncoding.encode(bytes)
        val ordered = routes.sortedBy { it.index }
        val ids = splitCarriers(payload, ModalIdPrefix, listOf(0) + ordered.map { it.index })
        return EncodedModalIds(ids.first(), ordered.zip(ids.drop(1)) { route, id -> ComponentId(route.uniqueId, id) })
    }

    internal fun decodeModal(id: String, fieldIds: List<ComponentId> = emptyList()): ModalSnapshot = guarded {
        if (!isMenuModal(id) || id.length > 100) throw InvalidMenuState("Invalid modal identifier")
        val first = id.substring(ModalIdPrefix.length)
        // Validate version before numeric routes, count, flags or decompression.
        validateProtocolVersion(byteArrayOf(WireEncoding.readHeaderByte(first).toByte()))
        validateCarrierIds(listOf(id) + fieldIds.map { it.customId })
        val routes = fieldIds.map { route(it.uniqueId) }
        validateModalRoutes(routes)
        val ordered = fieldIds.sortedBy { route(it.uniqueId).index }
        val bytes = WireEncoding.decode(first + ordered.joinToString("") { fragment(it) })
        validateProtocolVersion(bytes)
        if (bytes.size < 4) throw InvalidMenuState("Incomplete modal snapshot")
        val flags = bytes[1].toInt() and 255
        if (flags and 248 != 0) throw InvalidMenuState("Invalid modal snapshot flags")
        val fieldCount = bytes[2].toInt() and 255
        if (fieldCount > MaxComponentCount || fieldCount != fieldIds.size) throw InvalidMenuState("Missing or excessive modal carriers")
        val snapshot = unpack(byteArrayOf(bytes[0], (flags and 1).toByte()) + bytes.copyOfRange(3, bytes.size))
        validateArguments(snapshot, routes.filter { it.actionHash != 0 }.map { it.index }.toSet())
        ModalSnapshot(snapshot, decodeDefer((flags ushr 1) and 3), fieldCount)
    }

    private fun validateModalRoutes(routes: List<ComponentRoute>) {
        validateRoutes(routes)
        if (routes.map { it.index }.toSet() != (1..routes.size).toSet() || routes.any { it.defer != Defer.None }) {
            throw InvalidMenuState("Invalid modal field routes")
        }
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

    private fun validateRoutes(routes: List<ComponentRoute>) {
        if (routes.size > MaxComponentCount || routes.map { it.index }.distinct().size != routes.size) {
            throw InvalidMenuState("Excessive or duplicate component indices")
        }
    }

    private fun validateArguments(snapshot: MenuSnapshot, componentIndices: Set<Int>) {
        if (snapshot.arguments.size > 1024 || snapshot.arguments.keys.any { it !in componentIndices }) {
            throw InvalidMenuState("Action parameters reference an invalid component")
        }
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
