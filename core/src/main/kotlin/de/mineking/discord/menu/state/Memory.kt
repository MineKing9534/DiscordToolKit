package de.mineking.discord.menu.state

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Identity-based, typed key. Declare it once outside menu executions to reuse its stored value. */
class MemoryKey<T>(val scope: MemoryScope = MemoryScope.Key) : StoreKey<T, MemoryKey<*>>

/** Every scope belongs to a single runtime and is independent of individual message/modal instances. */
enum class MemoryScope {
    /** Shared by every menu and key path in the runtime. */
    Runtime,

    /** Shared by one declaring menu, including all of its key paths. Nested menus are separate. */
    Menu,

    /** Shared by one declaring menu and the current key path. This is the default; layout nesting does not introduce a key. */
    Key,
}

/**
 * A view of runtime-owned memory at a particular menu and key path.
 * Reads throw for absent keys; stored nulls are valid. Writes and removals do not request a rerender.
 * Writes require an active declaration or action body.
 * Individual operations are thread-safe; mutable values require their own concurrency safety.
 */
class MemoryStore internal constructor(
    private val values: ConcurrentHashMap<MemoryAddress, MemoryEntry>,
    private val locks: ConcurrentHashMap<MemoryAddress, Mutex>,
    private val menuId: String,
    private val path: List<String>,
    private val checkMutation: () -> Unit,
) : Store<MemoryKey<*>> {
    @Suppress("UNCHECKED_CAST")
    override operator fun <T> get(key: StoreKey<T, MemoryKey<*>>): T =
        checkNotNull(values[address(key)]) { "No memory value for key '$key'" }.value as T

    @Suppress("UNCHECKED_CAST")
    override fun <T> getOrNull(key: StoreKey<T, MemoryKey<*>>): T? = values[address(key)]?.value as T?

    override operator fun <T> set(key: StoreKey<T, MemoryKey<*>>, value: T) {
        checkMutation()
        values[address(key)] = MemoryEntry(value)
    }

    override operator fun contains(key: StoreKey<*, MemoryKey<*>>): Boolean = values.containsKey(address(key))

    override fun remove(key: StoreKey<*, MemoryKey<*>>) {
        checkMutation()
        values.remove(address(key))
    }

    /** Atomic suspending initialization, including null values. Exceptions are not cached. */
    @Suppress("UNCHECKED_CAST")
    internal suspend fun <T> getOrPut(key: MemoryKey<T>, initial: suspend () -> T): T {
        checkMutation()
        val address = address(key)
        return locks.computeIfAbsent(address) { Mutex() }.withLock {
            val existing = values[address]
            if (existing != null) {
                existing.value as T
            } else {
                initial().also { values[address] = MemoryEntry(it) }
            }
        }
    }

    private fun address(key: StoreKey<*, MemoryKey<*>>): MemoryAddress {
        val memoryKey = key as MemoryKey<*>
        return MemoryAddress(
            memoryKey,
            if (memoryKey.scope == MemoryScope.Runtime) null else menuId,
            if (memoryKey.scope == MemoryScope.Key) path else emptyList(),
        )
    }
}

internal class MenuMemory {
    private val values = ConcurrentHashMap<MemoryAddress, MemoryEntry>()
    private val locks = ConcurrentHashMap<MemoryAddress, Mutex>()

    fun scope(menuId: String, path: List<String>, checkMutation: () -> Unit): MemoryStore =
        MemoryStore(values, locks, menuId, path.toList(), checkMutation)
}

internal data class MemoryAddress(val key: MemoryKey<*>, val menuId: String?, val path: List<String>)
internal class MemoryEntry(val value: Any?)
