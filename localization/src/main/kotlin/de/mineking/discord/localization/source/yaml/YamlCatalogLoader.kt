package de.mineking.discord.localization.source.yaml

import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.source.CatalogLoader
import de.mineking.discord.localization.validation.internal.CatalogErrors
import java.nio.file.Path

/** Discovers sources, safely parses each file, and assembles one immutable catalog. */
class YamlCatalogLoader private constructor(private val discover: () -> List<CatalogFile>) : CatalogLoader {
    override fun load(): TranslationCatalog {
        val errors = CatalogErrors()
        val parser = YamlCatalogParser()
        val assembler = YamlCatalogAssembler(errors)
        for (file in discover()) {
            errors.collect("Localization file '${file.description}'") {
                assembler.add(parser.parse(file))
            }
        }
        errors.throwIfAny()
        return assembler.build()
    }

    companion object {
        fun directory(directory: Path): YamlCatalogLoader = YamlCatalogLoader {
            YamlSourceDiscovery().directory(directory)
        }

        fun resources(
            resourceDirectory: String = "localization",
            classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: YamlCatalogLoader::class.java.classLoader,
        ): YamlCatalogLoader = YamlCatalogLoader {
            YamlSourceDiscovery().resources(resourceDirectory, classLoader)
        }
    }
}
