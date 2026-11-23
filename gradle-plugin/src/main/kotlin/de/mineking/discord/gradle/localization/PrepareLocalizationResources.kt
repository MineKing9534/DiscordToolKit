package de.mineking.discord.gradle.localization

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.nio.file.Files
import javax.inject.Inject

/** Copies catalogs and indexes their relative paths so runtime loading also works inside JARs. */
@CacheableTask
abstract class PrepareLocalizationResources @Inject constructor(
    private val fileSystemOperations: FileSystemOperations,
) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val directory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun prepare() {
        fileSystemOperations.sync { spec ->
            spec.into(outputDirectory)
            spec.from(directory) { catalogs ->
                catalogs.include("**/*.yml", "**/*.yaml")
                catalogs.into("localization")
            }
        }
        val root = outputDirectory.dir("localization").get().asFile
        val paths = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList()
        require(paths.none { '\n' in it || '\r' in it || '\\' in it }) {
            "Localization filenames must not contain line breaks or backslashes"
        }
        Files.createDirectories(root.toPath())
        root.resolve("catalog.index").writeText(paths.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
    }
}
