package de.mineking.discord.test.menu.components

import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals

class ActionTypeSafetyTest {
    @Test
    fun `buttons accept mapped bound actions but reject unbound input`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            val mapped = action<Int>("mapped") { }.map<String> { it.toInt() }
            actionRow { button(mapped.bind("42"), "Mapped") }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, result, diagnostics)
        val (invalidResult, invalidDiagnostics) = compileMenuConsumer(
            """val number = action<Int>("n") { }; actionRow { button(number, "Unbound") }""",
        )
        assertEquals(ExitCode.COMPILATION_ERROR, invalidResult, invalidDiagnostics)
    }
}
