package de.mineking.discord.menu.internal

import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.menu.runtime.InvalidWireFormatVersion

internal const val SnapshotProtocolVersion = 5
internal const val ComponentIdPrefix = "dk."
internal const val ModalIdPrefix = "dm."

/** The first byte of every binary wire envelope, outside compression and routing metadata. */
internal fun validateProtocolVersion(bytes: ByteArray) {
    if (bytes.isEmpty()) throw InvalidMenuState("Missing menu protocol version")
    val version = bytes[0].toInt() and 255
    if (version != SnapshotProtocolVersion) {
        throw InvalidWireFormatVersion(version, SnapshotProtocolVersion)
    }
}

internal const val MaxSubmissionHandlers = 1024
