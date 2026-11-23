package de.mineking.discord.localization.source

/** Creates a catalog loader from format-independent source configuration. */
interface CatalogLoaderFactory {
    fun create(context: CatalogLoaderContext): CatalogLoader
}
