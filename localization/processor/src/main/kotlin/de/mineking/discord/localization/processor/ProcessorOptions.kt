package de.mineking.discord.localization.processor

import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.source.CatalogLoaderContext
import de.mineking.discord.localization.source.CatalogLoaderFactory
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.nio.file.Path
import java.util.Base64

internal class ProcessorOptions(private val options: Map<String, String>) {
    val basePackage: String = options["discord.localization.basePackage"].orEmpty()
    val factoryClass: String = options["discord.localization.loaderFactory"]
        ?: "de.mineking.discord.localization.source.yaml.YamlCatalogLoaderFactory"

    fun locales(): List<DiscordLocale> = requireNotNull(options["discord.localization.locales"]) {
        "Configure the KSP option discord.localization.locales for build-time bundle validation"
    }.split(',').map { value ->
        DiscordLocale.from(value).also {
            require(it != DiscordLocale.UNKNOWN) { "Unsupported Discord locale '$value'" }
        }
    }.also { require(it.isNotEmpty()) { "Configure at least one localization locale" } }

    fun loadCatalog(): TranslationCatalog {
        val name = factoryClass
        val type = try {
            Class.forName(name, true, ProcessorOptions::class.java.classLoader)
        } catch (e: ClassNotFoundException) {
            throw IllegalArgumentException(
                "Catalog loader factory '$name' was not found. Add its dependency to ksp/kspTest.",
                e,
            )
        }
        require(CatalogLoaderFactory::class.java.isAssignableFrom(type)) {
            "Catalog loader factory '$name' must implement CatalogLoaderFactory"
        }
        val factory = try {
            type.getConstructor().newInstance() as CatalogLoaderFactory
        } catch (e: ReflectiveOperationException) {
            throw IllegalArgumentException(
                "Cannot instantiate catalog loader factory '$name' using a public no-arg constructor: ${e.cause?.message ?: e.message ?: e.javaClass.name}",
                e,
            )
        }
        val prefix = "discord.localization.loaderOption."
        val context = CatalogLoaderContext(
            directory = options["discord.localization.directory"]?.let(Path::of),
            options = options.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) },
            inputs = options["discord.localization.inputs"].orEmpty().let { encoded ->
                if (encoded.isEmpty()) {
                    emptyList()
                } else {
                    encoded.split(',').map { value ->
                        Path.of(String(Base64.getDecoder().decode(value), Charsets.UTF_8))
                    }
                }
            },
        )
        return factory.create(context).load()
    }
}
