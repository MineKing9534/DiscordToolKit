package de.mineking.discord.menu.internal

import de.mineking.discord.menu.runtime.InvalidMenuState

/** One ASCII symbol covers every message/modal carrier ordinal; '.' is reserved as its delimiter. */
internal const val CarrierSuffixAlphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"

internal fun validateCarrierIds(ids: List<String>) {
    if (ids.any { it.isEmpty() || it.length > 100 }) throw InvalidMenuState("Invalid menu custom ID")
    if (ids.distinct().size != ids.size) throw InvalidMenuState("Duplicate component custom IDs")
}

internal fun carrierFragment(id: String): String {
    val separator = id.indexOf('.')
    if (separator < 0) return id
    val suffix = id.substring(separator + 1)
    if (suffix.length != 1 || suffix[0] !in CarrierSuffixAlphabet) {
        throw InvalidMenuState("Invalid fragment disambiguator")
    }
    return id.substring(0, separator)
}
