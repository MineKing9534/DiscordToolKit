package de.mineking.discord.localization.runtime

import de.mineking.discord.localization.LocalizationInternalApi
import de.mineking.discord.localization.catalog.BundleSchema

/** Provider-only configuration receiver. Its typed parameter functions are generated from the bundle interface. */
class BundleBinding<B : Any> internal constructor(private val schema: BundleSchema) {
    private val providers = linkedMapOf<String, () -> Any?>()
    private var frozen = false

    @LocalizationInternalApi
    fun provide(name: String, provider: () -> Any?) {
        check(!frozen) { "This localization binding has already been completed" }
        require(schema.arguments.any { it.name == name }) { "Unknown shared argument '$name' in ${schema.namespace}" }
        require(name !in providers) { "Shared argument '$name' was bound more than once" }
        providers[name] = provider
    }

    internal fun freeze(): Map<String, () -> Any?> {
        check(!frozen) { "This localization binding has already been completed" }
        val missing = schema.arguments.map { it.name }.filter { it !in providers }
        require(missing.isEmpty()) { "Missing shared arguments for ${schema.namespace}: ${missing.joinToString()}" }
        frozen = true
        return providers.toMap()
    }
}
