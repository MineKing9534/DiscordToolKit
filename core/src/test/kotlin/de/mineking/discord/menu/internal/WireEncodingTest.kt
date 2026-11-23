package de.mineking.discord.menu.internal

import java.text.Normalizer
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WireEncodingTest {
    @Test
    fun `vectors and every tail width round trip`() {
        assertEquals("", WireEncoding.encode(byteArrayOf()))
        assertContentEquals(byteArrayOf(), WireEncoding.decode(""))
        assertEquals("媒腻㐤┖ꈳ埳", WireEncoding.encode("hello world".toByteArray()))
        assertEquals("hello world", WireEncoding.decode("媒腻㐤┖ꈳ埳").decodeToString())
        val random = Random(12345)
        for (size in 0..1024) {
            val bytes = random.nextBytes(size)
            assertContentEquals(bytes, WireEncoding.decode(WireEncoding.encode(bytes)))
        }
        val all = ByteArray(256) { it.toByte() }
        assertContentEquals(all, WireEncoding.decode(WireEncoding.encode(all)))
        for (byte in 0..255) {
            val bytes = byteArrayOf(byte.toByte())
            assertContentEquals(bytes, WireEncoding.decode(WireEncoding.encode(bytes)))
        }
    }

    @Test
    fun `entire fixed repertoire is BMP normalization safe and delimiter free`() {
        val repertoire = mutableSetOf<Char>()
        // Two symbols encode 30 bits plus a one-filled two-bit secondary tail.
        for (index in 0..32767) {
            val text = WireEncoding.encode(byteArrayOf((index ushr 7).toByte(), (index shl 1).toByte()))
            repertoire += text.first()
            assertEquals(index ushr 7, WireEncoding.readHeaderByte(text.take(1)))
        }
        // 14 bytes are 112 bits: seven full symbols followed by an exact 7-bit tail.
        for (index in 0..127) {
            repertoire += WireEncoding.encode(ByteArray(13) + byteArrayOf(index.toByte())).last()
        }
        assertEquals(32768 + 128, repertoire.size)
        for (c in repertoire) {
            assertTrue(!c.isSurrogate() && c.code > 127 && c != '.')
            assertEquals(c.toString(), Normalizer.normalize(c.toString(), Normalizer.Form.NFKC))
        }
    }

    @Test
    fun `reject invalid characters padding nonfinal tails and alternate encodings`() {
        for (bad in listOf("a", ".", " ", "\n", "\uD800", "Ҡ", "ƀ", "ʟ", "ʟҠ", "Ҡƀ")) {
            assertFailsWith<IllegalArgumentException>(bad) { WireEncoding.decode(bad) }
        }
        for (bad in listOf("", ".", "ʟ", "\uD800")) {
            assertFailsWith<IllegalArgumentException> { WireEncoding.readHeaderByte(bad) }
        }
        val prefix = WireEncoding.encode(byteArrayOf(42, 0)).take(1)
        assertEquals(42, WireEncoding.readHeaderByte(prefix))
        assertFailsWith<IllegalArgumentException> { WireEncoding.decode(prefix) }
    }
}
