package de.mineking.discord.localization.validation

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.CatalogNode
import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.validation.internal.CatalogErrors
import de.mineking.discord.localization.validation.internal.Mf1Message
import de.mineking.discord.localization.validation.internal.Mf1Pattern
import net.dv8tion.jda.api.interactions.DiscordLocale

/** Validates format-independent catalogs against Kotlin-declared bundle contracts. */
object CatalogValidator {
    private fun locales(catalog: TranslationCatalog): Map<DiscordLocale, LocaleCatalog> =
        catalog.locales.mapValues { (_, root) -> LocaleCatalog(root) }

    /** Validates every present locale version of a bundle. Missing versions may use a complete default bundle. */
    fun validate(catalog: TranslationCatalog, schema: BundleSchema, defaultLocale: DiscordLocale? = null) {
        compile(catalog, schema, defaultLocale)
    }

    /** Validates that every configured locale contains a complete version of the bundle. */
    fun validate(catalog: TranslationCatalog, schema: BundleSchema, requiredLocales: Collection<DiscordLocale>) {
        val locales = locales(catalog)
        require(requiredLocales.isNotEmpty()) { "At least one localization locale must be configured" }
        val errors = CatalogErrors()
        for (locale in requiredLocales.distinct()) {
            val localeCatalog = locales[locale]
            when {
                locale == DiscordLocale.UNKNOWN -> errors.add("The localization locales cannot contain UNKNOWN")
                localeCatalog == null || !localeCatalog.contains(schema.namespace) ->
                    errors.add("Missing bundle '${schema.namespace}' for ${locale.locale}")
                else -> localeCatalog.compile(schema, locale, errors)
            }
        }
        errors.throwIfAny()
    }

    internal fun compile(
        catalog: TranslationCatalog,
        schema: BundleSchema,
        defaultLocale: DiscordLocale?,
    ): Map<DiscordLocale, Map<String, Mf1Message>> {
        val locales = locales(catalog)
        val result = linkedMapOf<DiscordLocale, Map<String, Mf1Message>>()
        val errors = CatalogErrors()
        val present = locales.filterValues { it.contains(schema.namespace) }
        for ((locale, localeCatalog) in present) {
            result[locale] = localeCatalog.compile(schema, locale, errors)
        }
        if (present.isEmpty()) errors.add("No translations exist for bundle '${schema.namespace}'")
        if (defaultLocale != null && result[defaultLocale]?.size != schema.messages.size) {
            errors.add("Missing complete default bundle '${schema.namespace}' for ${defaultLocale.locale}")
        }
        errors.throwIfAny()
        return result
    }

    /** Property paths referenced by any locale, grouped by Kotlin message name for accessor generation. */
    fun propertyPaths(catalog: TranslationCatalog, schema: BundleSchema): Map<String, Set<String>> =
        propertyPaths(catalog, schema) { throw it }

    /** Reports all syntax errors after discovery; callers accepting partial paths must still validate before use. */
    fun propertyPaths(
        catalog: TranslationCatalog,
        schema: BundleSchema,
        onError: (LocalizationException) -> Unit,
    ): Map<String, Set<String>> {
        val locales = locales(catalog)
        val errors = CatalogErrors()
        val result = schema.messages.associate { message ->
            val key = "${schema.namespace}.${message.key}"
            val paths = linkedSetOf<String>()
            for ((locale, localeCatalog) in locales) {
                errors.collect {
                    paths += localeCatalog.propertyPaths(key, locale)
                }
            }
            message.name to paths.toSet()
        }
        errors.failure()?.let(onError)
        return result
    }
}

private class LocaleCatalog(private val root: CatalogNode.Section) {

    fun propertyPaths(key: String, locale: DiscordLocale): Collection<String> {
        val source = (root.node(key) as? CatalogNode.Message)?.value ?: return emptyList()
        return try {
            Mf1Pattern(source).names.values.filter { '.' in it }
        } catch (e: IllegalArgumentException) {
            throw LocalizationException("Invalid ICU MF1 message '$key' for ${locale.locale}: ${e.message}", e)
        }
    }

    fun contains(namespace: String): Boolean = root.node(namespace) != null

    fun compile(schema: BundleSchema, locale: DiscordLocale, errors: CatalogErrors): Map<String, Mf1Message> {
        val messages = linkedMapOf<String, Mf1Message>()
        for (message in schema.messages) {
            val key = "${schema.namespace}.${message.key}"
            errors.collect("Message '$key' for ${locale.locale}") {
                val source = (root.node(key) as? CatalogNode.Message)?.value ?: throw LocalizationException(
                    "Incomplete bundle '${schema.namespace}' for ${locale.locale}: missing '$key'",
                )
                messages[message.name] = Mf1Message(source, locale, schema, message)
            }
        }
        return messages
    }
}
