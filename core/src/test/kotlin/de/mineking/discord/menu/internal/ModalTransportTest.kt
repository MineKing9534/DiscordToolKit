package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.components.IdGenerator
import de.mineking.discord.menu.runtime.InvalidMenuState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ModalTransportTest {
    @Test
    fun `zero one and forty fields use the same stream and minimal empty suffixes`() {
        val codec = MenuCodec()
        for (count in listOf(0, 1, 40)) {
            val routes = (1..count).map { ComponentRoute(0, Defer.None, it) }
            val encoded = codec.encodeModalIds(MenuSnapshot("x", emptyMap()), Defer.None, routes.reversed())
            assertEquals((1..count).map { ".${CarrierSuffixAlphabet[it]}" }, encoded.fieldIds.map { it.customId })
            if (count == 40) {
                assertEquals(".a", encoded.fieldIds[35].customId)
                assertEquals(".e", encoded.fieldIds[39].customId)
            }
            assertEquals(count, codec.decodeModal(encoded.modalId, encoded.fieldIds.reversed()).fieldCount)
            if (count > 0) {
                assertFailsWith<InvalidMenuState> {
                    codec.decodeModal(encoded.modalId, encoded.fieldIds.map { it.copy(customId = ".01") })
                }
            }
        }
    }

    @Test
    fun `fragment suffix validates exactly one alphabet symbol without an expected ordinal`() {
        for (symbol in CarrierSuffixAlphabet) {
            assertEquals("", carrierFragment(".$symbol"))
            assertEquals("中", carrierFragment("中.$symbol"))
        }
        assertEquals("中", carrierFragment("中"))
        for (invalid in listOf(".10", ".36", ".", ".a.extra", ".!", "中.a.extra")) {
            assertFailsWith<InvalidMenuState> { carrierFragment(invalid) }
        }
    }

    @Test
    fun `duplicate fragments are shortened for unique ordinal suffixes without losing payload`() {
        val payload = "中".repeat(297)
        val routes = (1..3).map { ComponentRoute(it * 123, Defer.None, it) }
        val generator = IdGenerator(payload, ModalIdPrefix)
        val header = generator.next()
        val fields = routes.map { ComponentId(it.uniqueId, generator.next()) }
        generator.finish()
        val ids = listOf(header) + fields.map { it.customId }
        assertEquals(routes.map { it.uniqueId }, fields.map { it.uniqueId })
        assertEquals(ids.size, ids.distinct().size)
        assertEquals(100, fields[1].customId.length)
        assertEquals("中".repeat(98) + ".2", fields[1].customId)
        assertEquals(
            payload,
            carrierFragment(header.removePrefix(ModalIdPrefix)) + fields.map { field ->
                carrierFragment(field.customId)
            }.joinToString(""),
        )
    }
}
