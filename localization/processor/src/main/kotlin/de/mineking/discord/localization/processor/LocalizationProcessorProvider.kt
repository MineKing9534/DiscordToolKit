package de.mineking.discord.localization.processor

import com.google.devtools.ksp.KSApiFeatures
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.validate
import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.validation.CatalogValidator

/** Verifies Kotlin-declared bundles against a catalog and generates read-only implementations. */
class LocalizationProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor = LocalizationProcessor(environment)
}

private class LocalizationProcessor(private val environment: SymbolProcessorEnvironment) : SymbolProcessor {
    override val apiFeatures = KSApiFeatures(enableBackingFields = true, enableContextParameters = true)

    private val options = ProcessorOptions(environment.options)
    private val catalog: Result<TranslationCatalog> by lazy { runCatching { options.loadCatalog() } }
    private val reader = BundleReader(options.basePackage)
    private val writer = BundleWriter(environment.codeGenerator)
    private val models = linkedMapOf<String, BundleModel>()

    override fun process(resolver: Resolver): List<KSAnnotated> =
        resolver.getSymbolsWithAnnotation("de.mineking.discord.localization.LocalizationBundle")
            .mapNotNull { processBundle(it) }.toList()

    private fun processBundle(symbol: KSAnnotated): KSAnnotated? {
        if (!symbol.validate(apiFeatures = apiFeatures)) return symbol
        val declaration = symbol as? KSClassDeclaration
        if (declaration == null) {
            environment.logger.error("@LocalizationBundle requires an interface", symbol)
            return null
        }
        val name = declaration.qualifiedName?.asString().orEmpty()
        if (name in models) return null
        try {
            val locales = options.locales()
            val catalog = catalog.getOrElse { failure ->
                val seen = mutableSetOf(failure)
                val causes = generateSequence(failure) { it.cause?.takeIf(seen::add) }
                    .joinToString(": ") { it.message ?: it.javaClass.name }
                environment.logger.error(
                    "Cannot load localization catalog using factory '${options.factoryClass}': $causes",
                    symbol,
                )
                return null
            }
            val failures = mutableListOf<IllegalArgumentException>()
            val model = reader.read(declaration, catalog) { failures += it }
            require(models.values.none { it.schema.namespace == model.schema.namespace }) {
                "Duplicate bundle namespace '${model.schema.namespace}'"
            }
            try {
                CatalogValidator.validate(catalog, model.schema, locales)
            } catch (e: IllegalArgumentException) {
                failures += e
            }
            if (failures.isNotEmpty()) {
                throw LocalizationException(
                    failures.flatMap { it.message.orEmpty().lines() }.distinct().joinToString("\n"),
                    failures.first(),
                )
            }
            writer.write(model)
            models[name] = model
        } catch (e: IllegalArgumentException) {
            environment.logger.error(e.message ?: "Cannot generate localization bundle $name", symbol)
        }
        return null
    }

    override fun finish() {
        writer.writeService(models.values)
    }
}
