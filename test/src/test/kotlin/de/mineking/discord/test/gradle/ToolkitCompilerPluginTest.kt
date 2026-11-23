package de.mineking.discord.test.gradle

import org.gradle.testkit.runner.TaskOutcome
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolkitCompilerPluginTest {
    @Test
    fun `default toolkit plugin compiles and runs state references without localization`() = fixture(ToolkitPluginMode.Enabled)

    @Test
    fun `disabled state references compile and run explicit handles without a compiler artifact`() = fixture(ToolkitPluginMode.Disabled)

    @Test
    fun `plain Kotlin compiles and runs explicit handles without the toolkit plugin or compiler artifact`() = fixture(ToolkitPluginMode.Absent)

    private fun fixture(mode: ToolkitPluginMode) {
        val root = Files.createTempDirectory("toolkit-compiler-fixture")
        try {
            val fixture = ToolkitGradleFixture(root, mode)
            fixture.prepare()
            assertFalse(Files.exists(root.resolve("localization")))
            assertEquals(mode == ToolkitPluginMode.Enabled, Files.exists(root.resolve("repo/${fixture.compilerArtifactPath}")))
            val result = fixture.run()
            assertEquals(TaskOutcome.SUCCESS, result.task(":compileKotlin")?.outcome, result.output)
            assertEquals(TaskOutcome.SUCCESS, result.task(":verifyToolkitConfiguration")?.outcome, result.output)
            assertEquals(TaskOutcome.SUCCESS, result.task(":runFixture")?.outcome, result.output)
            assertTrue("toolkit-fixture-ok" in result.output, result.output)
            assertFalse(Files.exists(root.resolve("localization")))
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
