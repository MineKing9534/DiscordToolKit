package de.mineking.discord.test.menu.components

import org.jetbrains.kotlin.cli.common.ExitCode
import kotlin.test.Test
import kotlin.test.assertEquals

class ScopeTypeSafetyTest {
    @Test
    fun `lazy components and initialization preserve typed state and receiver capabilities`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            var count by state("count", 0)
            val (value, insert) = captureComponents {
                initialize {
                    val originalInput: Unit = input
                    count = 1
                }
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
    fun `scope boundaries reject incompatible insertion and initialization declarations`() {
        val (result, diagnostics) = compileMenuConsumer(
            """
            val (_, insert) = captureComponents { text("Deferred") }
            actionRow { insert() }
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, result, diagnostics)
        val (initializationResult, initializationDiagnostics) = compileMenuConsumer("initialize { state(\"inside\", 0) }")
        assertEquals(ExitCode.COMPILATION_ERROR, initializationResult, initializationDiagnostics)
    }
}
