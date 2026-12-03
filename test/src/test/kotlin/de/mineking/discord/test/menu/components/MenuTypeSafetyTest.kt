package de.mineking.discord.test.menu.components

import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals

class ActionTypeSafetyTest {
    @Test
    fun `mapped and bound actions preserve their remaining input`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            val mapped = action<Int>("mapped") { }.map<String> { it.toInt() }
            actionRow { button(mapped.bind("42"), "Mapped") }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
    }

    @Test
    fun `unbound inputs cannot be used by buttons`() {
        val (result, diagnostics) = compileMenuConsumer(
            """val number = action<Int>("n") { }; actionRow { button(number, "Unbound") }""",
        )
        assertEquals(ExitCode.COMPILATION_ERROR, result, diagnostics)
    }
}

class ScopeTypeSafetyTest {
    @Test
    fun `lazy components preserve receiver capabilities and typed results`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            val (value, insert) = lazyComponent {
                initialize { val originalInput: Unit = input }
                actionRow { button(Action.None, "Deferred") }
                42
            }
            val number: Int = value
            insert()
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
    }

    @Test
    fun `lazy components cannot be inserted into an incompatible parent`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            val (_, insert) = lazyComponent { text("Deferred") }
            actionRow { insert() }
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, result, diagnostics)
    }

    @Test
    fun `initialize can assign predeclared typed state`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            var count by state("count", 0)
            initialize {
                val originalInput: Unit = input
                count = 1
            }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
    }

    @Test
    fun `initialize cannot declare state`() {
        val (result, diagnostics) = compileMenuConsumer("initialize { state(\"inside\", 0) }")
        assertEquals(ExitCode.COMPILATION_ERROR, result, diagnostics)
    }
}

class StorageTypeSafetyTest {
    @Test
    fun `declarations initialize stores and actions have typed read write access`() {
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
    }

    @Test
    fun `actions cannot initialize stores and stores reject incompatible keys and values`() {
        val invalidBodies = listOf(
            """action("bad") { memory(MemoryKey<Int>(MemoryScope.Menu)) { 0 } }""",
            """action("bad") { cache(CacheKey<Int>()) { 0 } }""",
            """memory[MemoryKey<Int>(MemoryScope.Menu)] = "wrong";""",
            """cache[CacheKey<Int>()] = "wrong";""",
            """val value = memory[CacheKey<Int>()]""",
            """val value = cache[MemoryKey<Int>(MemoryScope.Menu)]""",
            """val value = memory.getOrNull(CacheKey<Int>())""",
            """val key: StoreKey<Any, CacheKey<*>> = CacheKey<Int>()""",
        )
        for (body in invalidBodies) {
            val (result, diagnostics) = compileMenuConsumer(body)
            assertEquals(ExitCode.COMPILATION_ERROR, result, "$body\n$diagnostics")
        }
    }
}

class ModalTypeSafetyTest {
    @Test
    fun `modal submissions expose typed field values`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            runtime.registerModalMenu("fields") {
                title("Form")
                val name: ModalValue<String> = modalValue { label("Name") { textInput(action = it.bind()) } }
                onSubmit { val n: String = name.value() }
            }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
    }

    @Test
    fun `modal values cannot be read during rendering`() {
        val (result, diagnostics) = compileMenuConsumer(
            """runtime.registerModalMenu("bad") { val value = modalValue<String>(); val s = value.value() }""",
        )
        assertEquals(ExitCode.COMPILATION_ERROR, result, diagnostics)
    }
}
