package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.action
import de.mineking.discord.menu.key
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.CacheKey
import de.mineking.discord.menu.state.CacheScope
import de.mineking.discord.menu.state.CacheStore
import de.mineking.discord.menu.state.MemoryKey
import de.mineking.discord.menu.state.MemoryScope
import de.mineking.discord.menu.state.MemoryStore
import de.mineking.discord.menu.state.Store
import de.mineking.discord.menu.state.state
import de.mineking.discord.menu.submenu
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MenuStorageTest {
    @Test
    fun `cache scopes control sharing across key paths for every store operation`() = runTest {
        assertEquals(CacheScope.Key, CacheKey<Int>().scope)
        for (scope in CacheScope.entries) {
            val entry = CacheKey<Int>(scope)
            val runtime = MenuRuntime()
            val menu = runtime.registerMessageMenu("cache-paths") {
                cache(entry) { 0 }
                lateinit var left: CacheStore
                key("left") {
                    left = cache
                    if (scope == CacheScope.Key) {
                        assertNull(cache.getOrNull(entry))
                        assertFalse(entry in cache)
                    } else {
                        assertEquals(0, cache[entry])
                    }
                    cache[entry] = 1
                }
                assertEquals(if (scope == CacheScope.Key) 0 else 1, cache[entry])
                key("right") {
                    assertEquals(if (scope == CacheScope.Key) 2 else 1, cache(entry) { 2 })
                    cache[entry] = 3
                }
                assertEquals(if (scope == CacheScope.Key) 1 else 3, left[entry])
                left.remove(entry)
                assertFalse(entry in left)
                assertNull(left.getOrNull(entry))
                if (scope == CacheScope.Key) {
                    assertEquals(0, cache[entry])
                    key("right") { assertEquals(3, cache[entry]) }
                } else {
                    assertFalse(entry in cache)
                    key("right") { assertNull(cache.getOrNull(entry)) }
                }
                actionRow { button(Action.None, "Value") }
            }
            runtime.create(menu, testMenuContext())
        }
    }

    @Test
    fun `transaction cache shares across parent and child menus but every scope expires with its transaction`() = runTest {
        val scopes = listOf(CacheScope.Transaction, CacheScope.Menu, CacheScope.Key)
        val entries = scopes.associateWith { CacheKey<Any>(it) }
        val initialized = scopes.associateWith { 0 }.toMutableMap()
        suspend fun DeclarationScope.populateCache() {
            for (path in listOf("a", "b")) {
                key(path) {
                    for (scope in scopes) {
                        cache(entries.getValue(scope)) {
                            initialized[scope] = initialized.getValue(scope) + 1
                            Any()
                        }
                    }
                }
            }
        }
        fun counts() = scopes.map(initialized::getValue)
        val runtime = MenuRuntime()
        val root = runtime.registerMessageMenu("cache-menus") {
            populateCache()
            val child = submenu("child") {
                populateCache()
                val refresh = action("refresh") { rerender() }
                actionRow { button(refresh, "Refresh") }
            }
            val open = action("open") { replyMenu(child) }
            actionRow { button(open, "Open") }
        }
        val first = runtime.create(root, testMenuContext())
        assertEquals(listOf(1, 1, 2), counts())
        val child = assertIs<MenuResult.ReplyMenu>(
            runtime.handle(first.componentIds, first.customIds.single(), testMenuContext()),
        ).message
        // Opening a menu starts a new transaction, which reconstructs its parent before the child.
        assertEquals(listOf(3, 4, 8), counts())
        val refreshed = assertIs<MenuResult.Updated>(
            runtime.handle(child.componentIds, child.customIds.single(), testMenuContext()),
        ).message
        assertEquals(listOf(4, 6, 12), counts())
        runtime.handle(refreshed.componentIds, refreshed.customIds.single(), testMenuContext())
        assertEquals(listOf(5, 8, 16), counts())
    }

    @Test
    fun `stores distinguish absent and null values and retained views keep their key path`() = runTest {
        val runtimeKey = MemoryKey<String?>()
        assertEquals(MemoryScope.Key, runtimeKey.scope)
        val transactionKey = CacheKey<String?>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("store-views") {
            lateinit var nestedMemory: MemoryStore
            lateinit var nestedCache: CacheStore
            key("nested") {
                nestedMemory = memory
                nestedCache = cache
                assertNull(memory(runtimeKey) { null })
                assertNull(cache(transactionKey) { null })
                assertNull(memory(runtimeKey) { error("Null is already initialized") })
                assertNull(cache(transactionKey) { error("Null is already initialized") })
            }
            assertFalse(runtimeKey in memory)
            assertFalse(transactionKey in cache)
            assertTrue(runtimeKey in nestedMemory)
            assertTrue(transactionKey in nestedCache)
            assertNull(nestedMemory[runtimeKey])
            assertNull(nestedCache[transactionKey])
            assertNull(nestedMemory.getOrNull(runtimeKey))
            assertNull(nestedCache.getOrNull(transactionKey))
            assertNull(memory.getOrNull(runtimeKey))
            assertNull(cache.getOrNull(transactionKey))
            assertFailsWith<IllegalStateException> { memory[runtimeKey] }
            assertFailsWith<IllegalStateException> { cache[transactionKey] }
            val runtimeStore: Store<MemoryKey<*>> = nestedMemory
            val transactionStore: Store<CacheKey<*>> = nestedCache
            runtimeStore[runtimeKey] = "runtime"
            transactionStore[transactionKey] = "transaction"
            assertEquals("runtime", runtimeStore.getOrNull(runtimeKey))
            assertEquals("transaction", transactionStore.getOrNull(transactionKey))
            key("nested") {
                assertEquals("runtime", memory[runtimeKey])
                assertEquals("transaction", cache[transactionKey])
            }
            repeat(2) {
                nestedMemory.remove(runtimeKey)
                nestedCache.remove(transactionKey)
            }
            assertFalse(runtimeKey in nestedMemory)
            assertFalse(transactionKey in nestedCache)
            assertNull(runtimeStore.getOrNull(runtimeKey))
            assertNull(transactionStore.getOrNull(transactionKey))
            assertFailsWith<IllegalStateException> { nestedMemory[runtimeKey] }
            assertFailsWith<IllegalStateException> { nestedCache[transactionKey] }
            actionRow { button(Action.None, "Value") }
        }
        runtime.create(menu, testMenuContext())
    }

    @Test
    fun `transaction cache reuses suspended initialization and action writes through final rendering`() = runTest {
        val runtimeKey = MemoryKey<Any>(MemoryScope.Menu)
        val transactionKey = CacheKey<Any>()
        val replacement = Any()
        val declarations = mutableListOf<Any>()
        var memoryInitializations = 0
        var cacheInitializations = 0
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("store-lifetimes") {
            var count by state("count", 0)
            val shared = memory(runtimeKey) {
                memoryInitializations++
                Any()
            }
            val cached = cache(transactionKey) {
                cacheInitializations++
                yield()
                Any()
            }
            declarations += cached
            val change = action("change") {
                assertSame(shared, memory[runtimeKey])
                assertSame(cached, cache[transactionKey])
                cache[transactionKey] = replacement
                count++
            }
            actionRow { button(change, "Change $count") }
        }
        val first = runtime.create(menu, testMenuContext())
        assertEquals(1, cacheInitializations)
        val updated = runtime.handle(first.componentIds, first.customIds.single(), testMenuContext())
        assertTrue(updated is MenuResult.Updated)
        assertSame(replacement, declarations.last())
        assertEquals(2, cacheInitializations)
        runtime.create(menu, testMenuContext())
        assertEquals(3, cacheInitializations)
        assertEquals(1, memoryInitializations)
    }

    @Test
    fun `failed initializers do not populate either store`() = runTest {
        val runtimeKey = MemoryKey<String>(MemoryScope.Menu)
        val transactionKey = CacheKey<String>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("store-retry") {
            assertFailsWith<IllegalArgumentException> { memory(runtimeKey) { throw IllegalArgumentException() } }
            assertFailsWith<IllegalArgumentException> { cache(transactionKey) { throw IllegalArgumentException() } }
            assertFalse(runtimeKey in memory)
            assertFalse(transactionKey in cache)
            assertEquals("retried", memory(runtimeKey) { "retried" })
            assertEquals("retried", cache(transactionKey) { "retried" })
            actionRow { button(Action.None, "Value") }
        }
        runtime.create(menu, testMenuContext())
    }

    @Test
    fun `action store mutations do not rerender and retained views reject writes after completion`() = runTest {
        val runtimeKey = MemoryKey<Int>(MemoryScope.Menu)
        val transactionKey = CacheKey<Int>()
        val retainedWrites = mutableListOf<() -> Unit>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("store-mutations") {
            memory(runtimeKey) { 0 }
            cache(transactionKey) { 0 }
            val declarationMemory = memory
            val declarationCache = cache
            val change = action("change") {
                declarationMemory[runtimeKey] = 1
                declarationCache[transactionKey] = 1
                assertEquals(1, memory[runtimeKey])
                assertEquals(1, cache[transactionKey])
                val runtimeView = memory
                val transactionView = cache
                retainedWrites += { runtimeView[runtimeKey] = 2 }
                retainedWrites += { runtimeView.remove(runtimeKey) }
                retainedWrites += { transactionView[transactionKey] = 2 }
                retainedWrites += { transactionView.remove(transactionKey) }
                retainedWrites += { declarationMemory[runtimeKey] = 2 }
                retainedWrites += { declarationMemory.remove(runtimeKey) }
                retainedWrites += { declarationCache[transactionKey] = 2 }
                retainedWrites += { declarationCache.remove(transactionKey) }
            }
            actionRow { button(change, "Change") }
        }
        val first = runtime.create(menu, testMenuContext())
        assertEquals(MenuResult.Unchanged, runtime.handle(first.componentIds, first.customIds.single(), testMenuContext()))
        assertEquals(8, retainedWrites.size)
        retainedWrites.forEach { write -> assertFailsWith<IllegalStateException> { write() } }
    }
}
