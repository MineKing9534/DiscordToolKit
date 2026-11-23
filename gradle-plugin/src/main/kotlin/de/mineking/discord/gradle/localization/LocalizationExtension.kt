package de.mineking.discord.gradle.localization

import net.dv8tion.jda.api.interactions.DiscordLocale
import org.gradle.api.Action
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import javax.inject.Inject

/** Build-time catalog loading and generated bundle configuration. */
abstract class LocalizationExtension @Inject constructor(objects: ObjectFactory) {
    internal val loaderConfiguration = objects.newInstance(LocalizationLoader::class.java)
    internal val resourceConfiguration = objects.newInstance(LocalizationResources::class.java)

    /** Kotlin package prefix removed from inferred bundle packages, on package-segment boundaries. */
    val basePackage: Property<String> = objects.property(String::class.java).convention("")
    /** Locales that every declared bundle must provide. Defaults to English (US). */
    val locales: ListProperty<DiscordLocale> = objects.listProperty(DiscordLocale::class.java)
        .convention(listOf(DiscordLocale.ENGLISH_US))

    /** The factory artifact must be explicitly added to ksp/kspTest dependencies. */
    fun loader(configure: Action<LocalizationLoader>) = configure.execute(loaderConfiguration)

    /** Packages catalogs in main resources, also inherited by tests, independently of the build-time loader. */
    fun resources(configure: Action<LocalizationResources>) = configure.execute(resourceConfiguration)
}

abstract class LocalizationLoader @Inject constructor(objects: ObjectFactory) {
    /** Fully qualified build-time CatalogLoaderFactory class, loaded from the processor classpath. */
    val factoryClass: Property<String> = objects.property(String::class.java).convention(YAML_FACTORY)
    /** Catalog root; defaults to project/localization regardless of the selected factory. */
    val directory: DirectoryProperty = objects.directoryProperty()
    val options: MapProperty<String, String> = objects.mapProperty(String::class.java, String::class.java)
        .convention(emptyMap())
    /** Additional files tracked by Gradle and exposed as CatalogLoaderContext.inputs, including provider-backed task outputs. */
    val inputs: ConfigurableFileCollection = objects.fileCollection()

    internal companion object {
        const val YAML_FACTORY = "de.mineking.discord.localization.source.yaml.YamlCatalogLoaderFactory"
    }
}

abstract class LocalizationResources @Inject constructor(objects: ObjectFactory) {
    /** Catalog root to package; defaults to the loader directory. */
    val directory: DirectoryProperty = objects.directoryProperty()
}
