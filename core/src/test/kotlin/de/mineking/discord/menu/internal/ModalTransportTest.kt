package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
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
            val encoded = codec.encodeModalWithInputs(MenuSnapshot("x", emptyMap()), Defer.None, routes)
            assertEquals((1..count).map { ".${it.toString(36)}" }, encoded.fieldIds.map { it.customId })
            assertEquals(count, codec.decodeModal(encoded.modalId, encoded.fieldIds.reversed()).fieldCount)
            if (count > 0) {
                assertFailsWith<InvalidMenuState> {
                    codec.decodeModal(encoded.modalId, encoded.fieldIds.map { it.copy(customId = ".01") })
                }
            }
        }
    }

    @Test
    fun `duplicate fragments are shortened for unique minimal numeric suffixes without losing payload`() {
        val payload = "中".repeat(297)
        val ids = splitCarriers(payload, "dm.", listOf(0, 1, 2, 3))
        assertEquals(ids.size, ids.distinct().size)
        assertEquals(100, ids[2].length)
        assertEquals(payload, ids.first().removePrefix("dm.") + ids.drop(1).mapIndexed { index, id -> carrierFragment(id, index + 1) }.joinToString(""))
    }
}
