package de.mineking.discord.menu.internal

/** Canonical Base32768, MSB-first, with one-filled tail padding (not Unicode normalization).
 * Alphabet/packing: qntm/base32768, commit 61f7546b66a3080d8379ccbc597b354051022328.
 * Copyright (c) 2021 qntm; MIT notice distributed in META-INF/licenses/base32768-LICENSE.txt.
 */
internal object WireEncoding {
    private fun expand(ranges: String): String = buildString {
        ranges.chunked(2).forEach { pair -> for (c in pair[0]..pair[1]) append(c) }
    }

    private val primary = expand("ҠҿԀԟڀڿݠޟ߀ߟကဟႠႿᄀᅟᆀᆟᇠሿበቿዠዿጠጿᎠᏟᐠᙟᚠᛟកសᠠᡟᣀᣟᦀᦟ᧠᧿ᨠᨿᯀᯟᰀᰟᴀᴟ⇠⇿⋀⋟⍀⏟␀␟─❟➀➿⠀⥿⦠⦿⨠⩟⪀⪿⫠⭟ⰀⰟⲀⳟⴀⴟⵀⵟ⺠⻟㇀㇟㐀䶟䷀龿ꀀꑿ꒠꒿ꔀꗿꙀꙟꚠꛟ꜀ꝟꞀꞟꡀꡟ")
    private val secondary = expand("ƀƟɀʟ")
    private val indices = IntArray(65536) { -1 }.also { table ->
        check(primary.length == 32768 && secondary.length == 128)
        primary.forEachIndexed { index, c -> table[c.code] = index }
        secondary.forEachIndexed { index, c -> table[c.code] = index + 32768 }
    }

    fun encode(bytes: ByteArray): String = buildString {
        var buffer = 0
        var bits = 0
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 255)
            bits += 8
            if (bits >= 15) {
                bits -= 15
                append(primary[(buffer ushr bits) and 32767])
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        if (bits != 0) {
            val width = if (bits <= 7) 7 else 15
            val index = (buffer shl (width - bits)) or ((1 shl (width - bits)) - 1)
            append(if (width == 7) secondary[index] else primary[index])
        }
    }

    /** Reads a complete first 15-bit symbol only; a carrier prefix is NOT a padded block. */
    fun readHeaderByte(fragment: String): Int {
        require(fragment.isNotEmpty()) { "Missing wire header" }
        val index = indices[fragment[0].code]
        require(index in 0..32767) { "Invalid wire header symbol" }
        return index ushr 7
    }

    fun decode(text: String): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        text.forEachIndexed { position, c ->
            val entry = indices[c.code]
            require(entry >= 0) { "Invalid Base32768 symbol" }
            val tail = entry >= 32768
            require(!tail || position == text.lastIndex) { "Nonfinal Base32768 tail" }
            val width = if (tail) 7 else 15
            buffer = (buffer shl width) or (if (tail) entry - 32768 else entry)
            bits += width
            while (bits >= 8) {
                bits -= 8
                output.write((buffer ushr bits) and 255)
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        require(buffer == (1 shl bits) - 1) { "Invalid Base32768 padding" }
        val bytes = output.toByteArray()
        require(encode(bytes) == text) { "Noncanonical Base32768 encoding" }
        return bytes
    }
}
