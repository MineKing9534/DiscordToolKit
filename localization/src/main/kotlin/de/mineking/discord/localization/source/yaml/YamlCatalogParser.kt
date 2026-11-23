package de.mineking.discord.localization.source.yaml

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.validation.internal.CatalogErrors
import net.dv8tion.jda.api.interactions.DiscordLocale
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.exceptions.YamlEngineException
import java.io.IOException

internal data class ParsedYaml(val locale: DiscordLocale, val namespace: String, val value: Any, val description: String)

/** Safe YAML decoding, separate from source discovery and tree assembly. */
internal class YamlCatalogParser {
    private val settings = LoadSettings.builder()
        .setAllowDuplicateKeys(false)
        .setAllowRecursiveKeys(false)
        .setMaxAliasesForCollections(0)
        .setCodePointLimit(2_000_000)
        .build()

    fun parse(file: CatalogFile): ParsedYaml {
        val relative = file.path.split('/')
        require(relative.size >= 2) { "Place YAML files inside a locale directory: ${file.description}" }
        val locale = DiscordLocale.from(relative.first())
        require(locale != DiscordLocale.UNKNOWN) { "Unsupported Discord locale directory: ${file.description}" }
        val namespace = relative.drop(1).joinToString(".").substringBeforeLast('.')
        val value = try {
            file.open().use { Load(settings).loadFromReader(it) } ?: emptyMap<String, String>()
        } catch (e: YamlEngineException) {
            throw LocalizationException("Cannot read localization YAML '${file.description}': ${e.message}", e)
        } catch (e: IOException) {
            throw LocalizationException("Cannot read localization YAML '${file.description}': ${e.message}", e)
        }
        return ParsedYaml(locale, namespace, value, file.description)
    }
}

/** Assembles dotted namespaces while retaining explicit empty mappings and rejecting shape collisions. */
internal class YamlCatalogAssembler(private val errors: CatalogErrors) {
    private val builder = TranslationCatalog.Builder()

    fun add(file: ParsedYaml) {
        flatten(file.namespace, file.value, file.locale, file.description)
    }

    fun build(): TranslationCatalog = builder.build()

    private fun flatten(prefix: String, value: Any, locale: DiscordLocale, file: String) {
        when (value) {
            is Map<*, *> -> {
                builder.section(locale, prefix)
                for ((key, child) in value) {
                    errors.collect("Localization file '$file'") {
                        require(key is String && key.isNotEmpty()) { "YAML keys must be nonempty strings in $file" }
                        val item = requireNotNull(child) { "Null localization value '$prefix.$key' in $file" }
                        flatten("$prefix.$key", item, locale, file)
                    }
                }
            }
            is String -> builder.put(locale, prefix, value)
            else -> throw LocalizationException("Localization '$prefix' must be a string or mapping in $file")
        }
    }
}
