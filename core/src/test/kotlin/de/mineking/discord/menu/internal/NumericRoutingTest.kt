package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NumericRoutingTest {
    @Test
    fun `action hashes leave bit 30 for the global flag within positive signed IDs`() {
        assertEquals(0x3FFFFF, MaxActionHash)
        assertEquals(2_326_050, actionHash("6:legacy11:kotlin.Unit"))
        for (key in (0..1023).map { "action:$it" }) {
            assertTrue(actionHash(key) in 0..MaxActionHash)
        }
        for (defer in listOf(Defer.None, Defer.Edit, Defer.Reply(false), Defer.Reply(true))) {
            for (index in listOf(1, MaxComponentCount)) {
                for (global in listOf(false, true)) {
                    val route = ComponentRoute(MaxActionHash, defer, index, global)
                    assertTrue(route.uniqueId > 0)
                    assertEquals(if (global) 1 shl 30 else 0, route.uniqueId and (1 shl 30))
                    assertEquals(route, decodeComponentRoute(route.uniqueId))
                }
            }
        }
    }

    @Test
    fun `component and global encoders reject hashes overlapping the global flag`() {
        val oversized = MaxActionHash + 1
        assertFailsWith<IllegalArgumentException> { ComponentRoute(oversized, Defer.Edit, 1) }
        assertFailsWith<IllegalArgumentException> { ComponentRoute(oversized, Defer.Edit, 1, global = true) }
        assertFailsWith<IllegalArgumentException> { ComponentRoute(0, Defer.Edit, 1, global = true) }
    }
}
