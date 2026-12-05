package de.mineking.discord.gradle

import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

internal class GradleFixture(private val directory: Path) {
    fun write(path: String, content: String) {
        val file = directory.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(directory.toFile())
        .withPluginClasspath()
        .withTestKitDir(File(checkNotNull(System.getProperty("toolkit.test.gradle.user.home"))))
        .withGradleInstallation(File(checkNotNull(System.getProperty("toolkit.test.gradle.home"))))
        .withArguments(*arguments, "--offline", "--console=plain", "--no-watch-fs")
}
