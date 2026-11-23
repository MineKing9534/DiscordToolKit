package de.mineking.discord.command

import de.mineking.discord.LocalizedString
import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions

/** Shared receiver for reusable slash-command registration functions, at any logical depth. */
@CommandDsl
interface CommandRegistrationScope {
    fun slashCommand(name: String, description: LocalizedString, configure: SlashCommandBuilder.() -> Unit)

    fun slashCommand(name: String, description: String, configure: SlashCommandBuilder.() -> Unit) =
        slashCommand(name, LocalizedString(description), configure)

    fun slashCommandGroup(name: String, description: LocalizedString, configure: SlashCommandGroupScope.() -> Unit)

    fun slashCommandGroup(name: String, description: String, configure: SlashCommandGroupScope.() -> Unit) =
        slashCommandGroup(name, LocalizedString(description), configure)
}

/** Defaults shared by this target. Individual native roots may override each field. */
@CommandDsl
interface RootCommandRegistrationScope : CommandRegistrationScope {
    var defaultPermissions: DefaultMemberPermissions
    var interactionContexts: Set<InteractionContextType>
    var integrationTypes: Set<IntegrationType>
    var nsfw: Boolean

    fun userCommand(name: LocalizedString, configure: UserCommandBuilder.() -> Unit)
    fun userCommand(name: String, configure: UserCommandBuilder.() -> Unit) = userCommand(LocalizedString(name), configure)

    fun messageCommand(name: LocalizedString, configure: MessageCommandBuilder.() -> Unit)
    fun messageCommand(name: String, configure: MessageCommandBuilder.() -> Unit) = messageCommand(LocalizedString(name), configure)
}

/** A logical group can override settings only when it is emitted as a native root command. */
@CommandDsl
interface SlashCommandGroupScope : CommandRegistrationScope, CommandSettingsScope
