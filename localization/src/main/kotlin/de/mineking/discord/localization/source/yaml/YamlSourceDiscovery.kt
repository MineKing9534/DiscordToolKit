package de.mineking.discord.localization.source.yaml

import de.mineking.discord.localization.LocalizationException
import java.io.IOException
import java.io.Reader
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path

internal data class CatalogFile(val path: String, val description: String, val open: () -> Reader)

/** Resolves logical paths to every distinct physical source, including resources in multiple JARs. */
internal class YamlSourceDiscovery {
    fun directory(directory: Path): List<CatalogFile> {
        require(Files.isDirectory(directory)) { "Localization directory does not exist: $directory" }
        return Files.walk(directory).use { paths ->
            paths.filter { Files.isRegularFile(it) && isYaml(it.fileName.toString()) }.sorted().map { file ->
                CatalogFile(
                    directory.relativize(file).toString().replace(file.fileSystem.separator, "/"),
                    file.toString(),
                ) { Files.newBufferedReader(file) }
            }.toList()
        }
    }

    fun resources(resourceDirectory: String, classLoader: ClassLoader): List<CatalogFile> {
        val root = resourceDirectory.trim('/')
        require(validPath(root)) { "Invalid localization resource directory '$resourceDirectory'" }
        val indexes = classLoader.getResources("$root/catalog.index").asSequence()
            .distinctBy { it.toExternalForm() }.sortedBy { it.toExternalForm() }.toList()
        require(indexes.isNotEmpty()) {
            "Missing localization resource index '$root/catalog.index'; apply the localization plugin and process resources"
        }
        return indexes.flatMap { index ->
            val paths = index.openStream().bufferedReader(Charsets.UTF_8).use { it.readLines() }
                .filter { it.isNotEmpty() }.toSortedSet()
            paths.map { relative ->
                require(validPath(relative) && isYaml(relative)) {
                    "Invalid indexed localization path '$relative' in '${index.toExternalForm()}'"
                }
                val url = resolveAgainst(index, relative)
                CatalogFile(relative, url.toExternalForm()) {
                    try {
                        url.openStream().reader(Charsets.UTF_8)
                    } catch (e: IOException) {
                        throw LocalizationException("Missing indexed localization resource '$root/$relative' in '$index'", e)
                    }
                }
            }
        }.distinctBy { it.description }
    }

    private fun resolveAgainst(index: URL, relative: String): URL {
        val path = URI(null, null, relative, null).toASCIIString()
        val base = index.toExternalForm().substringBeforeLast('/')
        return URI.create("$base/$path").toURL()
    }

    private fun validPath(path: String): Boolean =
        path.isNotEmpty() && '\\' !in path && path.split('/').none { it in setOf("", ".", "..") }

    private fun isYaml(path: String): Boolean = path.substringAfterLast('.') in setOf("yml", "yaml")
}
