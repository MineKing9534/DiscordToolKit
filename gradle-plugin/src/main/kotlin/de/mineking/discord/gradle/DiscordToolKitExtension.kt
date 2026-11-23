package de.mineking.discord.gradle

import de.mineking.discord.gradle.core.CoreExtension
import de.mineking.discord.gradle.localization.LocalizationExtension
import org.gradle.api.Action
import org.gradle.api.model.ObjectFactory
import javax.inject.Inject

/** Core compiler support is opt-in; localization is configured only when requested. */
abstract class DiscordToolKitExtension @Inject constructor(
    objects: ObjectFactory,
    private val enableLocalization: Action<LocalizationExtension>,
    private val enableCore: Action<Unit>,
    private val enableExtensions: Action<Unit>,
) {
    internal val coreOptions = objects.newInstance(CoreExtension::class.java)
    private val localizationOptions = objects.newInstance(LocalizationExtension::class.java)
    private var localizationEnabled = false
    private var coreEnabled = false
    private var extensionsEnabled = false

    /** Configures optional core compiler support. */
    fun core(configure: Action<CoreExtension>) {
        if (!coreEnabled) {
            coreEnabled = true
            enableCore.execute(Unit)
        }
        configure.execute(coreOptions)
    }

    /** Adds the optional extensions module dependency. */
    fun extensions() {
        if (!extensionsEnabled) {
            extensionsEnabled = true
            enableExtensions.execute(Unit)
        }
    }

    /** Enables KSP, localization dependencies, catalog validation and resource packaging. */
    fun localization(configure: Action<LocalizationExtension>) {
        if (!localizationEnabled) {
            localizationEnabled = true
            enableLocalization.execute(localizationOptions)
        }
        configure.execute(localizationOptions)
    }
}
