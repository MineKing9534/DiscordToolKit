package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.menu.runtime.InvalidWireFormatVersion
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolTest {
    private val codec = MenuCodec()
    private val decoder = WireEncoding
    private val snapshot = MenuSnapshot("protocol", emptyMap())
    private val route = ComponentRoute(123, Defer.Edit, 1)

    private fun changedVersion(payload: String, version: Int): String =
        WireEncoding.encode(decoder.decode(payload).also { it[0] = version.toByte() })

    @Test
    fun `unsupported versions expose unsigned values and precede body validation`() {
        for (version in (0 until 5) + listOf(127, 128, 255)) {
            val failure = assertFailsWith<InvalidWireFormatVersion> { validateProtocolVersion(byteArrayOf(version.toByte())) }
            assertEquals(version, failure.actualVersion)
            assertEquals(SnapshotProtocolVersion, failure.expectedVersion)
            val bad = codec.encodeMessageIds(snapshot, listOf(route)).single().copy(
                customId = "dk." + WireEncoding.encode(byteArrayOf(version.toByte(), -1, -1)).take(1) + "!",
            )
            assertFailsWith<InvalidWireFormatVersion> { codec.decode(listOf(bad)) }
        }
        assertFailsWith<InvalidMenuState> { validateProtocolVersion(byteArrayOf()) }
        assertTrue(codec.isMenuComponent("dk."))
        assertTrue(codec.isMenuModal("dm."))
        assertFalse(codec.isMenuComponent("dk0.old"))
        assertEquals("dk.", ComponentIdPrefix)
        assertEquals("dm.", ModalIdPrefix)
    }

    @Test
    fun `component route validation rejects duplicate excessive and invalid defer routes`() {
        for (modal in listOf(false, true)) {
            val valid = if (modal) route.copy(defer = Defer.None) else route
            validateComponentRoutes(listOf(valid.copy(index = 2)), modal)
            validateComponentRoutes((1..MaxComponentCount).map { valid.copy(index = it) }, modal)
            assertFailsWith<InvalidMenuState> { validateComponentRoutes(listOf(valid, valid), modal) }
            assertFailsWith<InvalidMenuState> {
                validateComponentRoutes((1..MaxComponentCount).map { valid.copy(index = it) } + valid, modal)
            }
        }
        validateComponentRoutes(listOf(ComponentRoute(0, Defer.Edit, 1)))
        validateComponentRoutes(listOf(ComponentRoute(0, Defer.None, 1)), modal = true)
        assertFailsWith<InvalidMenuState> {
            validateComponentRoutes(listOf(ComponentRoute(0, Defer.None, 1)))
        }
        assertFailsWith<InvalidMenuState> { validateComponentRoutes(listOf(route), modal = true) }
    }

    @Test
    fun `action binding validation rejects unavailable indices and excessive bindings`() {
        validateActionBindings(mapOf(1 to byteArrayOf(42)), setOf(1))
        assertFailsWith<InvalidMenuState> {
            validateActionBindings(mapOf(2 to byteArrayOf(42)), setOf(1))
        }
        // Inert routes contribute no actionable indices during preparation.
        assertFailsWith<InvalidMenuState> {
            validateActionBindings(mapOf(1 to byteArrayOf(42)), emptySet())
        }
        val arguments = (1..1024).associateWith { byteArrayOf() }
        validateActionBindings(arguments, arguments.keys)
        val excessive = arguments + (1025 to byteArrayOf())
        assertFailsWith<InvalidMenuState> { validateActionBindings(excessive, excessive.keys) }
    }

    @Test
    fun `raw serialization preserves bindings without component routes`() {
        val minimal = MenuSnapshot("x", emptyMap(), arguments = mapOf(2 to byteArrayOf(42)))
        val bytes = decoder.decode(codec.encode(minimal))
        assertContentEquals(byteArrayOf(SnapshotProtocolVersion.toByte(), 0, 1, 'x'.code.toByte(), 1, 2, 1, 42, 0), bytes)
        assertEquals(codec.encode(minimal), codec.encodeModal(minimal, Defer.None))
        val modalBytes = decoder.decode(codec.encodeModal(minimal, Defer.Edit))
        assertContentEquals(bytes.copyOf().also { it[1] = 2 }, modalBytes)
    }

    @Test
    fun `message snapshot puts menu identity before captures and state`() {
        val minimal = MenuSnapshot("x", emptyMap(), arguments = mapOf(1 to byteArrayOf(42)))
        val id = codec.encodeMessageIds(minimal, listOf(route)).single()
        val bytes = decoder.decode(id.customId.removePrefix("dk."))
        assertContentEquals(byteArrayOf(SnapshotProtocolVersion.toByte(), 0, 1, 'x'.code.toByte(), 1, 1, 1, 42, 0), bytes)
        val decoded = codec.decode(listOf(id))
        assertEquals("x", decoded.menuId)
        assertContentEquals(byteArrayOf(42), decoded.arguments.getValue(1))
    }

    @Test
    fun `only first carrier has prefix and other carriers use all 100 characters`() {
        val state = Random(17).nextBytes(420)
        val large = MenuSnapshot("component-fragments", mapOf(1 to state))
        val components = codec.encodeMessageIds(large, (1..4).map { ComponentRoute(123, Defer.Edit, it) })
        assertTrue(components.first().customId.startsWith("dk."))
        assertTrue(components.drop(1).none { it.customId.startsWith("dk.") })
        assertEquals(100, components[0].customId.length)
        assertEquals(100, components[1].customId.length)
        val bytes = decoder.decode(components.joinToString("") { it.customId.removePrefix("dk.").substringBefore('.') })
        assertEquals(SnapshotProtocolVersion, bytes[0].toInt())
        assertEquals(0, bytes[1].toInt())
        assertContentEquals(state, codec.decode(components.reversed()).state.getValue(1))
    }

    @Test
    fun `mixed stream shares captures with state and disambiguates empty trailing IDs`() {
        val routes = (1..10).map { ComponentRoute(123, Defer.Edit, it * 2, global = it % 2 == 0) }
        val mixed = snapshot.copy(state = mapOf(42 to ByteArray(200) { 7 }), arguments = mapOf(2 to byteArrayOf(), 4 to byteArrayOf(1, 2)))
        val ids = codec.encodeMessageIds(mixed, routes.reversed())
        assertEquals(ids.size, ids.map { it.customId }.distinct().size)
        assertTrue(ids.all { it.customId.isNotEmpty() && it.customId.length <= 100 })
        assertTrue(ids.drop(1).any { it.customId.startsWith('.') })
        ids.forEachIndexed { ordinal, id ->
            if (id.customId.startsWith('.')) assertEquals(".${CarrierSuffixAlphabet[ordinal]}", id.customId)
        }
        val emptyOrdinal = ids.indexOfFirst { it.customId.startsWith('.') }
        val differentSuffix = ids.toMutableList().also {
            it[emptyOrdinal] = it[emptyOrdinal].copy(customId = ".${CarrierSuffixAlphabet.last()}")
        }
        assertContentEquals(mixed.state.getValue(42), codec.decode(differentSuffix.reversed()).state.getValue(42))
        val decoded = codec.decode(ids.shuffled(Random(42)))
        assertContentEquals(mixed.state.getValue(42), decoded.state.getValue(42))
        assertContentEquals(byteArrayOf(), decoded.arguments.getValue(2))
        assertContentEquals(byteArrayOf(1, 2), decoded.arguments.getValue(4))
        assertFalse(decoded.arguments.containsKey(6))
        assertEquals(routes, ids.map { codec.route(it.uniqueId) })
        assertFailsWith<InvalidMenuState> { codec.decode(ids + ids.last()) }
        assertFailsWith<InvalidMenuState> { codec.decode(ids.map { it.copy(customId = ids.first().customId) }) }
    }

    @Test
    fun `missing middle and trailing empty message carriers retain bindings for omitted routes`() {
        val original = snapshot.copy(arguments = mapOf(2 to byteArrayOf(42), 4 to byteArrayOf(43)))
        val ids = codec.encodeMessageIds(original, (1..4).map { ComponentRoute(123, Defer.Edit, it) })
        assertTrue(ids.drop(1).all { it.customId.startsWith('.') })
        for (received in listOf(listOf(ids[0], ids[2], ids[3]), ids.dropLast(1), ids.take(1))) {
            val decoded = codec.decode(received.reversed())
            assertEquals(original.menuId, decoded.menuId)
            assertContentEquals(byteArrayOf(42), decoded.arguments.getValue(2))
            assertContentEquals(byteArrayOf(43), decoded.arguments.getValue(4))
        }
        val extra = ids.last().copy(uniqueId = route.copy(index = 5).uniqueId, customId = ".${CarrierSuffixAlphabet[4]}")
        assertEquals(original.menuId, codec.decode(ids + extra).menuId)
    }

    @Test
    fun `missing nonempty message carriers and excessive original ID lengths are rejected`() {
        val large = snapshot.copy(state = mapOf(1 to Random(9).nextBytes(220)))
        val carriers = codec.encodeMessageIds(large, (1..2).map { ComponentRoute(123, Defer.Edit, it) })
        val payload = carriers.joinToString("") { it.customId.removePrefix("dk.").substringBefore('.') }
        assertTrue(payload.length > 98)
        assertTrue(carrierFragment(carriers.last().customId).isNotEmpty())
        assertFailsWith<InvalidMenuState> { codec.decode(carriers.dropLast(1)) }
        assertFailsWith<InvalidMenuState> {
            codec.decode(carriers.dropLast(1) + carriers.last().copy(customId = "!"))
        }
        val oversized = listOf(
            carriers[0].copy(customId = "dk." + payload.take(98)),
            carriers[1].copy(customId = payload.drop(98)),
        )
        assertEquals(101, oversized[0].customId.length)
        assertFailsWith<InvalidMenuState> { codec.decode(oversized) }
    }

    @Test
    fun `message flags reject former count bits and uncompressed trailing bytes`() {
        val component = codec.encodeMessageIds(snapshot, listOf(route)).single()
        val bytes = decoder.decode(component.customId.removePrefix(ComponentIdPrefix))
        assertEquals(0, bytes[1].toInt())
        for (flags in listOf(2, 4, 8, 128, 255)) {
            val invalid = bytes.copyOf().also { it[1] = flags.toByte() }
            assertFailsWith<InvalidMenuState> {
                codec.decode(listOf(component.copy(customId = ComponentIdPrefix + WireEncoding.encode(invalid))))
            }
        }
        assertFailsWith<InvalidMenuState> {
            codec.decode(listOf(component.copy(customId = ComponentIdPrefix + WireEncoding.encode(bytes + byteArrayOf(0)))))
        }
    }

    @Test
    fun `omitted route bindings still validate index bounds and provided inert routes`() {
        val original = MenuSnapshot("x", emptyMap(), arguments = mapOf(2 to byteArrayOf(42)))
        val routes = (1..2).map { route.copy(index = it, defer = Defer.None) }
        val ids = codec.encodeMessageIds(original, routes)
        assertContentEquals(byteArrayOf(42), codec.decode(ids.take(1)).arguments.getValue(2))
        val inert = ids[1].copy(uniqueId = ComponentRoute(0, Defer.None, 2).uniqueId)
        assertFailsWith<InvalidMenuState> { codec.decode(listOf(ids[0], inert)) }

        val modal = codec.encodeModalIds(original, Defer.None, routes)
        assertContentEquals(byteArrayOf(42), codec.decodeModal(modal.modalId, modal.fieldIds.take(1)).snapshot.arguments.getValue(2))
        assertFailsWith<InvalidMenuState> {
            codec.decodeModal(modal.modalId, listOf(modal.fieldIds[0], modal.fieldIds[1].copy(uniqueId = inert.uniqueId)))
        }
        val boundaryBytes = decoder.decode(ids[0].customId.removePrefix(ComponentIdPrefix)).also { it[5] = 40 }
        val boundaryId = ids[0].copy(customId = ComponentIdPrefix + WireEncoding.encode(boundaryBytes))
        assertContentEquals(byteArrayOf(42), codec.decode(listOf(boundaryId)).arguments.getValue(40))
        val modalBoundaryBytes = decoder.decode(modal.modalId.removePrefix(ModalIdPrefix)).also { it[5] = 40 }
        val modalBoundarySnapshot = codec.decodeModal(
            ModalIdPrefix + WireEncoding.encode(modalBoundaryBytes),
            modal.fieldIds.take(1),
        ).snapshot
        assertContentEquals(byteArrayOf(42), modalBoundarySnapshot.arguments.getValue(40))
        for (index in listOf(0, 41)) {
            val bytes = decoder.decode(ids[0].customId.removePrefix(ComponentIdPrefix)).also { it[5] = index.toByte() }
            assertFailsWith<InvalidMenuState> {
                codec.decode(listOf(ids[0].copy(customId = ComponentIdPrefix + WireEncoding.encode(bytes))))
            }
            val modalBytes = decoder.decode(modal.modalId.removePrefix(ModalIdPrefix)).also { it[5] = index.toByte() }
            assertFailsWith<InvalidMenuState> {
                codec.decodeModal(ModalIdPrefix + WireEncoding.encode(modalBytes), modal.fieldIds.take(1))
            }
        }
    }

    @Test
    fun `compressed message and modal snapshots reject trailing encoded data`() {
        val compressed = snapshot.copy(state = mapOf(1 to ByteArray(200) { 42 }))
        val component = codec.encodeMessageIds(compressed, listOf(route)).single()
        val packed = decoder.decode(component.customId.removePrefix("dk."))
        assertEquals(1, packed[1].toInt())
        val bad = component.copy(customId = "dk." + WireEncoding.encode(packed + byteArrayOf(0)))
        assertFailsWith<InvalidMenuState> { codec.decode(listOf(bad)) }
        assertContentEquals(compressed.state.getValue(1), codec.decode(listOf(component)).state.getValue(1))

        val modal = codec.encodeModalIds(compressed, Defer.Edit).modalId
        val modalBytes = decoder.decode(modal.removePrefix("dm."))
        assertEquals(1, modalBytes[1].toInt() and 1)
        assertFailsWith<InvalidMenuState> {
            codec.decodeModal("dm." + WireEncoding.encode(modalBytes + byteArrayOf(0)))
        }
        assertContentEquals(compressed.state.getValue(1), codec.decodeModal(modal).snapshot.state.getValue(1))
    }

    @Test
    fun `global only captures span carriers without a menu identity or per action headers`() {
        val captures = Random(5).nextBytes(240)
        val global = MenuSnapshot("", emptyMap(), mapOf(1 to captures, 2 to byteArrayOf()))
        val ids = codec.encodeMessageIds(global, (1..4).map { ComponentRoute(42, Defer.Reply(true), it, global = true) })
        val decoded = codec.decode(ids.reversed())
        assertEquals("", decoded.menuId)
        assertTrue(decoded.state.isEmpty())
        assertContentEquals(captures, decoded.arguments.getValue(1))
        assertContentEquals(byteArrayOf(), decoded.arguments.getValue(2))
        assertFalse(decoded.arguments.containsKey(3))
        assertTrue(ids.all { codec.route(it.uniqueId).global })
    }

    @Test
    fun `modal version is checked before routes and header metadata`() {
        val id = codec.encodeModalIds(snapshot, Defer.Reply(true)).modalId
        assertEquals(ModalSnapshot(snapshot, Defer.Reply(true), 0), codec.decodeModal(id))
        for (version in (0 until SnapshotProtocolVersion) + listOf(255)) {
            assertFailsWith<InvalidWireFormatVersion> { codec.decodeModal("dm." + changedVersion(id.removePrefix("dm."), version)) }
        }
        val badFirst = WireEncoding.encode(byteArrayOf(-1, -1, -1)).take(1) + "!"
        assertFailsWith<InvalidWireFormatVersion> {
            codec.decodeModal("dm.$badFirst", listOf(de.mineking.discord.menu.components.ComponentId(0, "")))
        }
    }

    @Test
    fun `modal envelope has defer flags and shared binding table but no field count or submit hash`() {
        val minimal = MenuSnapshot("x", emptyMap())
        val bytes = decoder.decode(codec.encodeModalIds(minimal, Defer.None).modalId.removePrefix("dm."))
        assertContentEquals(byteArrayOf(SnapshotProtocolVersion.toByte(), 0, 1, 'x'.code.toByte(), 0, 0), bytes)
        val routes = (1..2).map { ComponentRoute(123, Defer.None, it, global = it == 2) }
        val encoded = codec.encodeModalIds(minimal.copy(arguments = mapOf(2 to byteArrayOf(42))), Defer.Reply(true), routes)
        val withFields = decoder.decode(encoded.modalId.removePrefix("dm."))
        assertContentEquals(byteArrayOf(SnapshotProtocolVersion.toByte(), 6, 1, 'x'.code.toByte(), 1, 2, 1, 42, 0), withFields)
        assertEquals(2, codec.decodeModal(encoded.modalId, encoded.fieldIds).fieldCount)
        assertContentEquals(byteArrayOf(42), codec.decodeModal(encoded.modalId, encoded.fieldIds).snapshot.arguments.getValue(2))
        assertEquals(Defer.Reply(true), codec.decodeModal(encoded.modalId, encoded.fieldIds).defer)
        for (payload in listOf(byteArrayOf(SnapshotProtocolVersion.toByte(), 0), byteArrayOf(SnapshotProtocolVersion.toByte(), 8, 2))) {
            assertFailsWith<InvalidMenuState> { codec.decodeModal("dm." + WireEncoding.encode(payload)) }
        }
    }

    @Test
    fun `modal field count derives from received fields with missing and extra empty carriers`() {
        val original = snapshot.copy(arguments = mapOf(2 to byteArrayOf(42), 4 to byteArrayOf(43)))
        val fields = (1..4).map { ComponentRoute(123, Defer.None, it) }
        val encoded = codec.encodeModalIds(original, Defer.None, fields)
        assertTrue(encoded.fieldIds.all { it.customId.startsWith('.') })
        val extra = encoded.fieldIds.last().copy(
            uniqueId = ComponentRoute(123, Defer.None, 5).uniqueId,
            customId = ".${CarrierSuffixAlphabet[5]}",
        )
        for (received in listOf(
            listOf(encoded.fieldIds[0], encoded.fieldIds[2], encoded.fieldIds[3]),
            encoded.fieldIds.dropLast(1),
            encoded.fieldIds.take(1),
            emptyList(),
            encoded.fieldIds + extra,
        )) {
            val decoded = codec.decodeModal(encoded.modalId, received.reversed())
            assertEquals(received.size, decoded.fieldCount)
            assertEquals(original.menuId, decoded.snapshot.menuId)
            assertContentEquals(byteArrayOf(42), decoded.snapshot.arguments.getValue(2))
            assertContentEquals(byteArrayOf(43), decoded.snapshot.arguments.getValue(4))
        }
        val bytes = decoder.decode(encoded.modalId.removePrefix(ModalIdPrefix))
        assertFailsWith<InvalidMenuState> {
            codec.decodeModal(ModalIdPrefix + WireEncoding.encode(bytes + byteArrayOf(0)), encoded.fieldIds)
        }
    }

    @Test
    fun `modal shared fragments sort numeric fields and reject missing nonempty duplicate and invalid IDs`() {
        val state = Random(42).nextBytes(250)
        val large = MenuSnapshot("fragments", mapOf(123 to state))
        val fields = (1..3).map { ComponentRoute(it * 123, Defer.None, it) }
        val encoded = codec.encodeModalIds(large, Defer.Reply(false), fields.reversed())
        assertTrue(encoded.modalId.startsWith("dm."))
        assertEquals(100, encoded.modalId.length)
        assertTrue((encoded.fieldIds.map { it.customId } + encoded.modalId).all { it.length <= 100 && it.none { c -> c.isSurrogate() } })
        val decoded = codec.decodeModal(encoded.modalId, encoded.fieldIds.reversed())
        assertContentEquals(state, decoded.snapshot.state.getValue(123))
        assertEquals(3, decoded.fieldCount)
        assertEquals(fields, encoded.fieldIds.map { codec.route(it.uniqueId) })
        assertTrue(carrierFragment(encoded.fieldIds.first().customId).isNotEmpty())
        assertFailsWith<InvalidMenuState> { codec.decodeModal(encoded.modalId, encoded.fieldIds.drop(1)) }
        assertFailsWith<InvalidMenuState> {
            codec.decodeModal(encoded.modalId, listOf(encoded.fieldIds.first().copy(customId = "!")) + encoded.fieldIds.drop(1))
        }
        assertFailsWith<InvalidMenuState> { codec.decodeModal(encoded.modalId, encoded.fieldIds + encoded.fieldIds.last()) }
        assertFailsWith<InvalidMenuState> { codec.decodeModal(encoded.modalId, encoded.fieldIds.map { it.copy(customId = encoded.fieldIds.first().customId) }) }
        assertFailsWith<InvalidMenuState> { codec.decodeModal(encoded.modalId, encoded.fieldIds.map { it.copy(customId = "x".repeat(101)) }) }
        assertFailsWith<InvalidMenuState> {
            codec.decodeModal(
                encoded.modalId,
                encoded.fieldIds.map { it.copy(uniqueId = ComponentRoute(123, Defer.Edit, 1).uniqueId) },
            )
        }
        assertFailsWith<InvalidMenuState> { codec.decodeModal("dm.F.old") }
    }
}
