package de.mineking.discord.gradle

import de.mineking.discord.gradle.localization.LocalizationExtension
import de.mineking.discord.gradle.localization.LocalizationSupport
import org.gradle.api.Action
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

/** Optional compiler conveniences and opt-in localization setup for DiscordToolKit. */
class DiscordToolKitPlugin : KotlinCompilerPluginSupportPlugin {
    override fun apply(target: Project) {
        target.pluginManager.apply("org.jetbrains.kotlin.jvm")
        target.extensions.getByType(JavaPluginExtension::class.java).toolchain.languageVersion
            .convention(JavaLanguageVersion.of(DiscordToolKitBuildConfig.JvmVersion))
        target.extensions.create(
            "discordToolKit",
            DiscordToolKitExtension::class.java,
            Action<LocalizationExtension> { LocalizationSupport.configure(target, it) },
            Action<Unit> {
                val core = "${DiscordToolKitBuildConfig.LibraryGroup}:core:${DiscordToolKitBuildConfig.LibraryVersion}"
                target.dependencies.add("implementation", core)
                target.pluginManager.withPlugin("java-library") { target.dependencies.add("api", core) }
            },
            Action<Unit> {
                val extensions = "${DiscordToolKitBuildConfig.LibraryGroup}:extensions:${DiscordToolKitBuildConfig.LibraryVersion}"
                target.dependencies.add("implementation", extensions)
                target.pluginManager.withPlugin("java-library") { target.dependencies.add("api", extensions) }
            },
        )
    }

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean =
        kotlinCompilation.target.platformType == KotlinPlatformType.jvm &&
            kotlinCompilation.target.project.extensions.getByType(DiscordToolKitExtension::class.java).coreOptions.stateReferences.get()

    override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> =
        kotlinCompilation.target.project.provider { emptyList() }

    override fun getCompilerPluginId(): String = "de.mineking.discord.toolkit"

    override fun getPluginArtifact(): SubpluginArtifact = SubpluginArtifact(
        DiscordToolKitBuildConfig.LibraryGroup,
        "compiler-plugin",
        DiscordToolKitBuildConfig.LibraryVersion,
    )
}
