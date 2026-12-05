package de.mineking.discord.test.localization

import de.mineking.discord.localization.catalog.ArgumentSchema
import de.mineking.discord.localization.catalog.ArgumentType
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.MessageSchema
import de.mineking.discord.test.localization.fixtures.CommonText
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.nio.file.Files
import java.nio.file.Path

internal val english = DiscordLocale.ENGLISH_US
internal val german = DiscordLocale.GERMAN

internal val schema = BundleSchema(
    "test.example",
    listOf(ArgumentSchema("count", ArgumentType.Int)),
    listOf(
        MessageSchema("title", "title"),
        MessageSchema("entry", "nested.entry", listOf(ArgumentSchema("name", ArgumentType.String))),
    ),
)

internal fun writeCatalogFile(root: Path, path: String, content: String) {
    val file = root.resolve(path)
    Files.createDirectories(file.parent)
    Files.writeString(file, content)
}

internal fun withTemporaryDirectory(block: (Path) -> Unit) {
    val root = Files.createTempDirectory("localization-test")
    try {
        block(root)
    } finally {
        root.toFile().deleteRecursively()
    }
}

internal fun withFixtureCatalog(block: (Path) -> Unit) = withTemporaryDirectory { directory ->
    val loader = CommonText::class.java.classLoader
    val paths = checkNotNull(loader.getResourceAsStream("localization/catalog.index"))
        .bufferedReader(Charsets.UTF_8).use { it.readLines() }.filter { it.isNotBlank() }
    for (path in paths) {
        val target = directory.resolve(path)
        Files.createDirectories(target.parent)
        checkNotNull(loader.getResourceAsStream("localization/$path")).use { source ->
            Files.copy(source, target)
        }
    }
    block(directory)
}
