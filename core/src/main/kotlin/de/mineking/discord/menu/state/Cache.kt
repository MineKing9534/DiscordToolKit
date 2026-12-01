package de.mineking.discord.menu.state

/**
 * Identity-based, typed key for a transaction-local value with explicit sharing.
 * Reuse the same instance across declarations and callbacks; a new key creates a separate entry.
 */
class CacheKey<T>(val scope: CacheScope = CacheScope.Key) : StoreKey<T, CacheKey<*>>

/** Sharing within one transaction. Every scope is discarded before the next transaction. */
enum class CacheScope {
    /** Shared by all declaring menus and key paths in the transaction. */
    Transaction,

    /** Shared by one declaring menu, across all of its key paths. Nested menus are separate. */
    Menu,

    /** Shared by one declaring menu and the current key path. This is the default. */
    Key,
}

/**
 * A view of the current transaction's cache at a particular menu and key path.
 * Values survive reconstruction, callbacks and final rendering, but not the next interaction.
 * Reads throw for absent keys; stored nulls are valid. Writes and removals do not request a rerender.
 * Writes require an active declaration or action body.
 */
class CacheStore internal constructor(
    private val values: MutableMap<CacheAddress, Any?>,
    private val menuId: String,
    private val path: List<String>,
    private val checkMutation: () -> Unit,
) : Store<CacheKey<*>> {
    @Suppress("UNCHECKED_CAST")
    override operator fun <T> get(key: StoreKey<T, CacheKey<*>>): T = synchronized(values) {
        val address = address(key)
        check(address in values) { "No cached value for key '$key'" }
        values[address] as T
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T> getOrNull(key: StoreKey<T, CacheKey<*>>): T? = values[address(key)] as T?

    override operator fun <T> set(key: StoreKey<T, CacheKey<*>>, value: T) {
        checkMutation()
        values[address(key)] = value
    }

    override operator fun contains(key: StoreKey<*, CacheKey<*>>): Boolean = values.containsKey(address(key))

    override fun remove(key: StoreKey<*, CacheKey<*>>) {
        checkMutation()
        values.remove(address(key))
    }

    /** Intended for sequential declarations; the suspending initializer is not single-flight. */
    internal suspend fun <T> getOrPut(key: CacheKey<T>, initial: suspend () -> T): T {
        checkMutation()
        if (key in this) return get(key)
        return initial().also { values[address(key)] = it }
    }

    private fun address(key: StoreKey<*, CacheKey<*>>): CacheAddress {
        val cacheKey = key as CacheKey<*>
        return CacheAddress(
            if (cacheKey.scope == CacheScope.Transaction) null else menuId,
            if (cacheKey.scope == CacheScope.Key) path else emptyList(),
            cacheKey,
        )
    }
}

internal data class CacheAddress(val menuId: String?, val path: List<String>, val key: CacheKey<*>)
