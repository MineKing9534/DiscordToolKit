package de.mineking.discord.menu.state

/** A typed key whose family [K] determines which store accepts it. Keys use identity equality. */
sealed interface StoreKey<T, out K>

/**
 * Heterogeneous, typed storage restricted to a key family [K].
 * Memory stores use `MemoryKey<*>`; transaction caches use `CacheKey<*>`.
 * Initializers belong to declaration scopes, not this interface.
 */
interface Store<K> {
    /** Reads an existing value, including null; throws [IllegalStateException] if absent. */
    operator fun <T> get(key: StoreKey<T, K>): T

    /** Returns null for an absent entry or a stored null. Use [contains] to distinguish them. */
    fun <T> getOrNull(key: StoreKey<T, K>): T?

    /** Replaces or inserts a value without requesting a rerender. */
    operator fun <T> set(key: StoreKey<T, K>, value: T)

    operator fun contains(key: StoreKey<*, K>): Boolean

    /** Removes an entry if present, without requesting a rerender. */
    fun remove(key: StoreKey<*, K>)
}

operator fun <K> Store<K>.minusAssign(key: StoreKey<*, K>) = remove(key)
