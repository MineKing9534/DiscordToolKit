package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.runtime.InvalidMenuState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ModalTransportTest {
    @Test
    fun `forty fields roundtrip with minimal suffixes and malformed suffixes are rejected`() {
        val codec = MenuCodec()
        val routes = (1..40).map { ComponentRoute(0, Defer.None, it) }
        val encoded = codec.encodeModalIds(MenuSnapshot("x", emptyMap()), Defer.None, routes.reversed())
        assertEquals(".1", encoded.fieldIds.first().customId)
        assertEquals(".a", encoded.fieldIds[35].customId)
        assertEquals(".e", encoded.fieldIds.last().customId)
        assertEquals(40, codec.decodeModal(encoded.modalId, encoded.fieldIds.reversed()).fieldCount)
        assertFailsWith<InvalidMenuState> {
            codec.decodeModal(encoded.modalId, encoded.fieldIds.map { it.copy(customId = ".01") })
        }
        for (symbol in listOf('0', 'a', CarrierSuffixAlphabet.last())) {
            assertEquals("", carrierFragment(".$symbol"))
            assertEquals("中", carrierFragment("中.$symbol"))
        }
        assertEquals("中", carrierFragment("中"))
        for (invalid in listOf(".10", ".36", ".", ".a.extra", ".!", "中.a.extra")) {
            assertFailsWith<InvalidMenuState> { carrierFragment(invalid) }
        }
    }
}
