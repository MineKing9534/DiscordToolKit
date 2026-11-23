package de.mineking.discord.localization.runtime

import de.mineking.discord.localization.LocalizationInternalApi
import de.mineking.discord.localization.catalog.BundleSchema

@LocalizationInternalApi
interface BundleDefinition<B : Any> {
    val bundleType: Class<B>
    val schema: BundleSchema
    fun create(context: BoundBundle): B
}
