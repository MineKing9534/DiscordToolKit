package de.mineking.discord.test

import org.intellij.lang.annotations.Language
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files

/** Isolated public-API compilation, with the same runtime and target as the test suite. */
internal fun compileConsumer(
    @Language("kotlin") source: String,
    compilerPlugin: Boolean = false,
): Pair<ExitCode, String> {
    val directory = Files.createTempDirectory("toolkit-consumer-test")
    return try {
        val file = directory.resolve("Consumer.kt")
        Files.writeString(file, source)
        val arguments = mutableListOf(
            "-no-stdlib", "-no-reflect",
            "-classpath", checkNotNull(System.getProperty("menu.test.classpath")),
            "-jvm-target", checkNotNull(System.getProperty("toolkit.test.jvm.target")),
            "-d", directory.resolve("classes").toString(), file.toString(),
        )
        if (compilerPlugin) arguments += "-Xplugin=${checkNotNull(System.getProperty("toolkit.test.compiler.plugin"))}"
        val output = ByteArrayOutputStream()
        val result = PrintStream(output).use { K2JVMCompiler().exec(it, *arguments.toTypedArray()) }
        result to output.toString().take(4_000)
    } finally {
        directory.toFile().deleteRecursively()
    }
}
