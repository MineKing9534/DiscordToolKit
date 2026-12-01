package de.mineking.discord.menu.components

import de.mineking.discord.menu.internal.CarrierSuffixAlphabet
import de.mineking.discord.menu.runtime.MenuStateTooLarge

private const val MaxCustomIdLength = 100

/** Lazily distributes one encoded payload across custom IDs; numeric routing is prepared separately. */
class IdGenerator internal constructor(private val payload: String, private val prefix: String) {
    private var offset = 0
    private var count = 0
    private var capacity = 0
    private val used = mutableSetOf<String>()

    fun next(): String {
        check(count < CarrierSuffixAlphabet.length) { "Too many state carriers" }
        val marker = if (count == 0) prefix else ""
        var end = minOf(payload.length, offset + MaxCustomIdLength - marker.length)
        var id = marker + payload.substring(offset, end)
        val suffix = if (id.isEmpty() || id in used) ".${CarrierSuffixAlphabet[count]}" else ""
        if (suffix.isNotEmpty()) {
            end = minOf(payload.length, offset + MaxCustomIdLength - marker.length - suffix.length)
            id = marker + payload.substring(offset, end) + suffix
        }
        check(used.add(id)) { "Duplicate generated carrier" }
        offset = end
        count++
        capacity += MaxCustomIdLength - marker.length - suffix.length
        return id
    }

    internal fun finish() {
        if (offset != payload.length) throw MenuStateTooLarge(payload.length, capacity)
    }
}
