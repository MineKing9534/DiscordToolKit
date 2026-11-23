package de.mineking.discord.menu.internal

import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.menu.runtime.MenuStateTooLarge

/** Shared BMP fragmentation. Carrier zero owns the prefix; numeric indices disambiguate empty IDs. */
internal fun splitCarriers(payload: String, prefix: String, indices: List<Int>): List<String> {
    var offset = 0
    val used = mutableSetOf<String>()
    val result = indices.mapIndexed { position, index ->
        val marker = if (position == 0) prefix else ""
        var end = minOf(payload.length, offset + 100 - marker.length)
        var id = marker + payload.substring(offset, end)
        if (id.isEmpty() || id in used) {
            val suffix = ".${index.toString(36)}"
            end = minOf(payload.length, offset + 100 - marker.length - suffix.length)
            id = marker + payload.substring(offset, end) + suffix
        }
        check(used.add(id)) { "Duplicate generated carrier" }
        offset = end
        id
    }
    val available = indices.size * 100 - prefix.length - result.sumOf { id ->
        id.removePrefix(prefix).let { text -> text.indexOf('.').let { if (it < 0) 0 else text.length - it } }
    }
    if (offset != payload.length) throw MenuStateTooLarge(payload.length, available)
    return result
}

internal fun validateCarrierIds(ids: List<String>) {
    if (ids.any { it.isEmpty() || it.length > 100 }) throw InvalidMenuState("Invalid menu custom ID")
    if (ids.distinct().size != ids.size) throw InvalidMenuState("Duplicate component custom IDs")
}

internal fun carrierFragment(id: String, index: Int): String {
    val separator = id.indexOf('.')
    if (separator < 0) return id
    if (id.substring(separator + 1) != index.toString(36)) throw InvalidMenuState("Invalid fragment disambiguator")
    return id.substring(0, separator)
}
