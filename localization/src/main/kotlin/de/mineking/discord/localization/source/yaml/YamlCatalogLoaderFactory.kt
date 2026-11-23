package de.mineking.discord.localization.source.yaml

import de.mineking.discord.localization.source.CatalogLoader
import de.mineking.discord.localization.source.CatalogLoaderContext
import de.mineking.discord.localization.source.CatalogLoaderFactory

/** Creates YAML loaders for external catalog directories. */
class YamlCatalogLoaderFactory : CatalogLoaderFactory {
    override fun create(context: CatalogLoaderContext): CatalogLoader =
        YamlCatalogLoader.directory(requireNotNull(context.directory) { "A YAML catalog directory is required" })
}
