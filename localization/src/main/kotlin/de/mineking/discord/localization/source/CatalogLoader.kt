package de.mineking.discord.localization.source

import de.mineking.discord.localization.catalog.TranslationCatalog

/** Loads a format-independent translation catalog. */
fun interface CatalogLoader {
    fun load(): TranslationCatalog
}
