package de.mineking.discord.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.MessageCollectorAccess
import org.jetbrains.kotlin.config.messageCollector

@OptIn(ExperimentalCompilerApi::class, MessageCollectorAccess::class)
class DiscordToolkitCompilerPluginRegistrar : CompilerPluginRegistrar() {
    override val pluginId: String = "de.mineking.discord.toolkit"
    override val supportsK2: Boolean = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        IrGenerationExtension.registerExtension(StateRefIrGenerationExtension(configuration.messageCollector))
    }
}
