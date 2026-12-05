package de.mineking.discord.test.menu.components

import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals

class StorageTypeSafetyTest {
    @Test
    fun `stores preserve typed access and reject invalid keys values and initialization receivers`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            fun <K, T> replace(store: Store<K>, key: StoreKey<T, K>, value: T): T? {
                store[key] = value
                return store.getOrNull(key)
            }
            val runtimeKey = MemoryKey<Int>(MemoryScope.Menu)
            val transactionKey = CacheKey<String?>()
            memory(runtimeKey) { 0 }
            cache(transactionKey) { null }
            val runtimeStore: Store<MemoryKey<*>> = memory
            val transactionStore: Store<CacheKey<*>> = cache
            action("stores") {
                val count: Int = memory[runtimeKey]
                val value: String? = cache[transactionKey]
                val updated: Int? = replace(runtimeStore, runtimeKey, count + 1)
                val cached: String? = replace(transactionStore, transactionKey, value)
                val present: Boolean = runtimeKey in memory && transactionKey in cache
                memory.remove(runtimeKey)
                cache.remove(transactionKey)
            }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
        val invalidBodies = listOf(
            """action("bad") { memory(MemoryKey<Int>(MemoryScope.Menu)) { 0 } }""",
            """action("bad") { cache(CacheKey<Int>()) { 0 } }""",
            """memory[MemoryKey<Int>(MemoryScope.Menu)] = "wrong";""",
            """val value = memory.getOrNull(CacheKey<Int>())""",
            """val value = memory[CacheKey<Int>()]""",
            """val value = cache[MemoryKey<Int>(MemoryScope.Menu)]""",
            """val key: StoreKey<Any, CacheKey<*>> = CacheKey<Int>()""",
        )
        for (body in invalidBodies) {
            val (result, diagnostics) = compileMenuConsumer(body)
            assertEquals(ExitCode.COMPILATION_ERROR, result, "$body\n$diagnostics")
        }
    }
}
