package de.mineking.discord.test.menu.components

import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals

class ModalTypeSafetyTest {
    @Test
    fun `typed modal values are accessible only during submission`() {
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
        val (invalidResult, invalidDiagnostics) = compileMenuConsumer(
            """runtime.registerModalMenu("bad") { val value = modalValue<String>(); val s = value.value() }""",
        )
        assertEquals(ExitCode.COMPILATION_ERROR, invalidResult, invalidDiagnostics)
    }
}
