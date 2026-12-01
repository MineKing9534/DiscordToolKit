package de.mineking.discord.menu.internal

import de.mineking.discord.menu.components.IdGenerator
import de.mineking.discord.menu.runtime.MenuStateTooLarge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class IdGeneratorTest {
    @Test
    fun `prefix consumes only first carrier capacity and finish requires the whole payload`() {
        val generator = IdGenerator("中".repeat(198), ComponentIdPrefix)
        assertEquals(ComponentIdPrefix + "中".repeat(97), generator.next())
        assertFailsWith<MenuStateTooLarge> { generator.finish() }
        assertEquals("中".repeat(100), generator.next())
        assertFailsWith<MenuStateTooLarge> { generator.finish() }
        assertEquals("中", generator.next())
        generator.finish()
        assertEquals(".3", generator.next())
        generator.finish()
    }

    @Test
    fun `identical full fragments reserve suffix space without losing characters`() {
        val payload = "中".repeat(297)
        val generator = IdGenerator(payload, ComponentIdPrefix)
        val ids = List(4) { generator.next() }
        generator.finish()
        assertEquals("中".repeat(98) + ".2", ids[2])
        assertEquals("中".repeat(2), ids[3])
        assertEquals(ids.size, ids.distinct().size)
        assertEquals(
            payload,
            ids.mapIndexed { index, id ->
                carrierFragment(if (index == 0) id.removePrefix(ComponentIdPrefix) else id)
            }.joinToString(""),
        )
    }

    @Test
    fun `empty carriers exhaust the suffix alphabet without repeating IDs`() {
        val generator = IdGenerator("中", ModalIdPrefix)
        assertEquals(ModalIdPrefix + "中", generator.next())
        for (index in 1 until CarrierSuffixAlphabet.length) {
            assertEquals(".${CarrierSuffixAlphabet[index]}", generator.next())
        }
        generator.finish()
        assertFailsWith<IllegalStateException> { generator.next() }
    }
}
