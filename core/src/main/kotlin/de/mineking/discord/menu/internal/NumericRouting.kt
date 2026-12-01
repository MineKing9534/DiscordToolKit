package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.runtime.InvalidMenuState
import java.security.MessageDigest

internal const val MaxComponentCount = 40
// Bit 30 identifies global actions; JDA requires positive signed component IDs.
internal const val MaxActionHash = 0x3FFFFF
private const val IndexBits = 6
private const val DeferMask = 3
private const val ActionShift = 8
private const val IndexMask = (1 shl IndexBits) - 1
private const val GlobalFlag = 1 shl 30

internal val Defer.code: Int
    get() = when (this) {
        Defer.None -> 0
        Defer.Edit -> 1
        is Defer.Reply -> if (ephemeral) 3 else 2
    }

internal fun decodeDefer(code: Int): Defer = when (code) {
    0 -> Defer.None
    1 -> Defer.Edit
    2 -> Defer.Reply(false)
    3 -> Defer.Reply(true)
    else -> throw InvalidMenuState("Invalid defer mode")
}

/** Routing carried by a numeric component ID, independently of the snapshot in custom IDs. */
internal data class ComponentRoute(val actionHash: Int, val defer: Defer, val index: Int, val global: Boolean = false) {
    init {
        require(actionHash in 0..MaxActionHash) { "Action hashes must fit in 22 bits" }
        require(index in 1..MaxComponentCount) { "Invalid component index" }
        require(actionHash != 0 || !global) { "The no-action reference must be local" }
    }

    val uniqueId: Int
        get() = (actionHash shl ActionShift) or (defer.code shl IndexBits) or index or (if (global) GlobalFlag else 0)
}

internal fun decodeComponentRoute(uniqueId: Int): ComponentRoute {
    if (uniqueId <= 0) throw InvalidMenuState("A menu component must have a positive numeric ID")
    val index = uniqueId and IndexMask
    if (index !in 1..MaxComponentCount) throw InvalidMenuState("Invalid component index")
    val hash = (uniqueId ushr ActionShift) and MaxActionHash
    val global = uniqueId and GlobalFlag != 0
    val defer = decodeDefer((uniqueId ushr IndexBits) and DeferMask)
    if (hash == 0 && global) throw InvalidMenuState("An inert component cannot be global")
    return ComponentRoute(hash, defer, index, global)
}

internal fun validateComponentRoutes(routes: List<ComponentRoute>, modal: Boolean = false) {
    if (routes.size > MaxComponentCount || routes.map { it.index }.distinct().size != routes.size) {
        throw InvalidMenuState("Excessive or duplicate component indices")
    }
    if (modal) {
        if (routes.any { it.defer != Defer.None }) throw InvalidMenuState("Invalid modal field routes")
    } else if (routes.any { it.actionHash == 0 && it.defer != Defer.Edit }) {
        throw InvalidMenuState("Inert message controls must defer an edit")
    }
}

internal fun validateActionBindings(arguments: Map<Int, ByteArray>, componentIndices: Set<Int>) {
    if (arguments.size > 1024 || arguments.keys.any { it !in componentIndices }) {
        throw InvalidMenuState("Action parameters reference an invalid component")
    }
}

internal fun actionHash(key: String): Int {
    val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
    return ((hash[0].toInt() and 63) shl 16) or ((hash[1].toInt() and 255) shl 8) or (hash[2].toInt() and 255)
}
