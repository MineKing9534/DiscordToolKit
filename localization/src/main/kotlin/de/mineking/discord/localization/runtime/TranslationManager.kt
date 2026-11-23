@file:OptIn(de.mineking.discord.localization.LocalizationInternalApi::class)

package de.mineking.discord.localization.runtime

import de.mineking.discord.LocalizedString
import de.mineking.discord.LocalizedValue
import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.source.CatalogLoader
import de.mineking.discord.localization.validation.CatalogValidator
import de.mineking.discord.localization.validation.internal.Mf1Message
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.util.ServiceLoader

/** Locale-bound, complete bundles backed by ICU MessageFormat 1 catalogs. */
class TranslationManager(
    val defaultLocale: DiscordLocale,
    private val loader: CatalogLoader,
    classLoader: ClassLoader = defaultLocalizationClassLoader(),
) {
    init {
        require(defaultLocale != DiscordLocale.UNKNOWN) { "The default locale must be a supported Discord locale" }
    }

    private val definitions = ServiceLoader.load(
        BundleDefinition::class.java,
        classLoader,
    ).toList().let { definitions ->
        require(
            definitions.map { it.bundleType }.distinct().size == definitions.size,
        ) { "Duplicate localization bundle definitions" }
        definitions.associateBy { it.bundleType }
    }

    @Volatile
    private var catalogs = loadCatalogs()

    inline fun <reified B : Any> bind(
        locale: DiscordLocale,
        noinline configure: BundleBinding<B>.() -> Unit = {},
    ): B =
        bind(B::class.java, locale, configure)

    fun <B : Any> bind(
        type: Class<B>,
        locale: DiscordLocale,
        configure: BundleBinding<B>.() -> Unit = {},
    ): B {
        val definition = definition(type)
        val binding = BundleBinding<B>(definition.schema)
        configure(binding)
        val providers = binding.freeze()
        val available = catalogs.getValue(type)
        val selected = if (locale in available) locale else defaultLocale
        return definition.create(BoundBundle(definition.schema, available.getValue(selected), providers))
    }

    @JvmName("localizedString")
    inline fun <reified B : Any> localized(
        noinline configure: BundleBinding<B>.() -> Unit = {},
        noinline text: B.() -> String,
    ): LocalizedString = localized<B, String>(configure, text)

    inline fun <reified B : Any, T> localized(
        noinline configure: BundleBinding<B>.() -> Unit = {},
        noinline text: B.() -> T,
    ): LocalizedValue<T> = localized(B::class.java, configure, text)

    fun <B : Any, T> localized(
        type: Class<B>,
        configure: BundleBinding<B>.() -> Unit = {},
        text: B.() -> T,
    ): LocalizedValue<T> {
        val definition = definition(type)
        val available = catalogs.getValue(type)
        val binding = BundleBinding<B>(definition.schema)
        configure(binding)
        val providers = binding.freeze()
        val strings = available.mapValues { (_, messages) ->
            text(definition.create(BoundBundle(definition.schema, messages, providers)))
        }
        return LocalizedValue(strings.getValue(defaultLocale), strings)
    }

    /** Rejects invalid updates atomically. Existing bindings retain their complete catalog snapshot. */
    fun reload() {
        catalogs = loadCatalogs()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <B : Any> definition(type: Class<B>): BundleDefinition<B> = definitions[type] as? BundleDefinition<B>
        ?: throw LocalizationException(
            "No generated localization binding for ${type.name}; apply localization-processor with KSP",
        )

    private fun loadCatalogs(): Map<Class<*>, Map<DiscordLocale, Map<String, Mf1Message>>> {
        require(
            definitions.values.map { it.schema.namespace }.distinct().size == definitions.size,
        ) { "Duplicate localization bundle namespaces" }
        val catalog = loader.load()
        return definitions.mapValues { (_, definition) -> CatalogValidator.compile(catalog, definition.schema, defaultLocale) }
    }
}

private fun defaultLocalizationClassLoader(): ClassLoader =
    Thread.currentThread().contextClassLoader ?: TranslationManager::class.java.classLoader
