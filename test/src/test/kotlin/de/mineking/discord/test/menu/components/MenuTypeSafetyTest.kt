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
