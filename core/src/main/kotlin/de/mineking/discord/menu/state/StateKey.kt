package de.mineking.discord.menu.state

import java.nio.ByteBuffer
import java.security.MessageDigest

/** The readable path is execution-local; only [id] is persisted. */
data class StateKey(internal val id: Int, val path: String)

/** Stable, big-endian 32-bit identifier derived from the full UTF-8 scoped path. */
internal fun stateKeyId(path: String): Int =
    ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))).int
