package de.mineking.discord.menu.state

import java.util.concurrent.ConcurrentHashMap

/** Identity-based, typed key. Declare it once outside menu executions to reuse its stored value. */
class MemoryKey<T>(val scope: MemoryScope)

/** Every scope belongs to a single runtime and is independent of individual message/modal instances. */
enum class MemoryScope {
    /** Shared by every menu and key path in the runtime. */
    Runtime,

    /** Shared by one declaring menu, including all of its key paths. Nested menus are separate. */
    Menu,

    /** Shared by one declaring menu and the current key path. Layout nesting does not introduce a key. */
    Key,
}

internal class MenuMemory {
    private val values = ConcurrentHashMap<Address, Entry>()

    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: MemoryKey<T>, menuId: String, path: List<String>, initial: () -> T): T {
        val scope = key.scope
        val address = Address(
            key,
            if (scope == MemoryScope.Runtime) null else menuId,
            if (scope == MemoryScope.Key) path.toList() else emptyList(),
        )
        return values.computeIfAbsent(address) { Entry(initial()) }.value as T
    }

    private data class Address(val key: MemoryKey<*>, val menuId: String?, val path: List<String>)
    private class Entry(val value: Any?)
}
