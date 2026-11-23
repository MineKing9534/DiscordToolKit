package de.mineking.discord.gradle.localization

import com.google.devtools.ksp.gradle.KspAATask
import de.mineking.discord.gradle.DiscordToolKitBuildConfig
import net.dv8tion.jda.api.interactions.DiscordLocale
import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer
import java.util.Base64

/** Optional localization validation and resource packaging. */
internal object LocalizationSupport {
    fun configure(project: Project, extension: LocalizationExtension) {
        project.pluginManager.apply("com.google.devtools.ksp")
        val defaultDirectory = project.layout.projectDirectory.dir("localization")
        extension.loaderConfiguration.directory.convention(defaultDirectory)
        // Runtime packaging inherits the loader directory unless explicitly configured.
        extension.resourceConfiguration.directory.convention(
            extension.loaderConfiguration.directory,
        )
        configureDependencies(project)
        // Never instantiate a factory here: it belongs on the KSP processor classpath only.
        project.afterEvaluate {
            // Runtime packaging inherits the loader directory unless explicitly configured.
            if (extension.resourceConfiguration.directory.isPresent) {
                configureResources(project, extension)
            }
            configureKsp(project, extension)
        }
    }

    private fun configureKsp(project: Project, extension: LocalizationExtension) {
        val directory = extension.loaderConfiguration.directory
        val factory = extension.loaderConfiguration.factoryClass
        require(factory.isPresent && factory.get().isNotBlank()) { "Localization loader.factoryClass must be configured" }
        val loaderOptions = extension.loaderConfiguration.options
        val extraInputs = extension.loaderConfiguration.inputs
        val basePackage = extension.basePackage
        val locales = extension.locales.map { configured ->
            require(configured.isNotEmpty()) { "At least one localization locale must be configured" }
            require(configured.none { it == DiscordLocale.UNKNOWN }) { "The localization locales cannot contain UNKNOWN" }
            configured.joinToString(",") { it.locale }
        }
        val directoryOptions = directory.map { mapOf("discord.localization.directory" to it.asFile.absolutePath) }
            .orElse(emptyMap())
        project.tasks.withType(KspAATask::class.java).configureEach { task ->
            task.inputs.files(directory).withPropertyName("localization.directoryFiles")
                .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
            task.inputs.property("localization.directory", directory.map { it.asFile.absolutePath }.orElse(""))
            task.inputs.property("localization.loaderFactory", factory)
            task.inputs.property("localization.locales", locales)
            task.inputs.property("localization.basePackage", basePackage)
            task.kspConfig.incremental.set(false)
            task.kspConfig.processorOptions.put("discord.localization.loaderFactory", factory)
            task.kspConfig.processorOptions.putAll(directoryOptions)
            // Encode paths individually so separators and newlines in file names round-trip safely.
            task.kspConfig.processorOptions.put(
                "discord.localization.inputs",
                extraInputs.elements.map { locations ->
                    locations.map { it.asFile.absolutePath }.sorted().joinToString(",") { path ->
                        Base64.getEncoder().encodeToString(path.toByteArray(Charsets.UTF_8))
                    }
                },
            )
            task.kspConfig.processorOptions.put("discord.localization.basePackage", basePackage)
            task.kspConfig.processorOptions.put("discord.localization.locales", locales)
            task.inputs.property("localization.loaderOptions", loaderOptions)
            task.inputs.files(extraInputs).withPropertyName("localization.extraInputs")
                .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
            task.kspConfig.processorOptions.putAll(
                loaderOptions.map { options ->
                    options.mapKeys { (key, _) -> "discord.localization.loaderOption.$key" }
                },
            )
        }
    }

    private fun configureResources(project: Project, extension: LocalizationExtension) {
        project.extensions.getByType(SourceSetContainer::class.java).configureEach { sourceSet ->
            // Tests already inherit main resources; packaging again creates duplicate catalogs.
            if (sourceSet.name != "main") return@configureEach
            val task = project.tasks.register("prepareLocalizationResources", PrepareLocalizationResources::class.java) { resources ->
                resources.group = "localization"
                resources.description = "Prepares ${sourceSet.name} localization catalogs for the runtime classpath"
                resources.directory.set(extension.resourceConfiguration.directory)
                resources.outputDirectory.set(project.layout.buildDirectory.dir("generated/localization/${sourceSet.name}"))
            }
            sourceSet.resources.srcDir(task)
        }
    }

    private fun configureDependencies(project: Project) {
        val prefix = DiscordToolKitBuildConfig.LibraryGroup
        val version = DiscordToolKitBuildConfig.LibraryVersion
        val runtime = "$prefix:localization:$version"
        project.dependencies.add("implementation", runtime)
        project.pluginManager.withPlugin("java-library") { project.dependencies.add("api", runtime) }
        project.dependencies.add("ksp", "$prefix:localization-processor:$version")
        project.dependencies.add("kspTest", "$prefix:localization-processor:$version")
    }
}
