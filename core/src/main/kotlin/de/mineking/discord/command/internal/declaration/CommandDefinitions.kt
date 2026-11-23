package de.mineking.discord.command.internal.declaration

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.option.CommandChoice
import de.mineking.discord.command.runtime.AutocompleteScope
import de.mineking.discord.command.runtime.MessageCommandScope
import de.mineking.discord.command.runtime.SlashCommandScope
import de.mineking.discord.command.runtime.UserCommandScope
import net.dv8tion.jda.api.entities.channel.ChannelType
import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.Command
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions
import net.dv8tion.jda.api.interactions.commands.OptionType

internal data class RootSettings(
    val permissions: DefaultMemberPermissions,
    val contexts: Set<InteractionContextType>,
    val integrations: Set<IntegrationType>,
    val nsfw: Boolean,
)

internal data class CommandSettingsOverrides(
    val permissions: DefaultMemberPermissions? = null,
    val contexts: Set<InteractionContextType>? = null,
    val integrations: Set<IntegrationType>? = null,
    val nsfw: Boolean? = null,
) {
    val isEmpty: Boolean get() = permissions == null && contexts == null && integrations == null && nsfw == null

    fun resolve(defaults: RootSettings): RootSettings = RootSettings(
        permissions ?: defaults.permissions,
        contexts ?: defaults.contexts,
        integrations ?: defaults.integrations,
        nsfw ?: defaults.nsfw,
    )
}

internal sealed interface SlashNode {
    val name: String
    val description: LocalizedString
    val overrides: CommandSettingsOverrides
}

internal data class SlashLeaf(
    override val name: String,
    override val description: LocalizedString,
    val owner: Any,
    val options: List<OptionDefinition>,
    val replyMode: ReplyMode,
    val execute: suspend SlashCommandScope.() -> Unit,
    override val overrides: CommandSettingsOverrides,
) : SlashNode

internal data class SlashGroup(
    override val name: String,
    override val description: LocalizedString,
    val children: List<SlashNode>,
    override val overrides: CommandSettingsOverrides,
) : SlashNode

internal data class ContextDefinition(
    val name: LocalizedString,
    val type: Command.Type,
    val replyMode: ReplyMode,
    val overrides: CommandSettingsOverrides,
    val userHandler: (suspend UserCommandScope.() -> Unit)? = null,
    val messageHandler: (suspend MessageCommandScope.() -> Unit)? = null,
)

internal data class TargetDefinition(
    val target: CommandTarget,
    val settings: RootSettings,
    val slash: List<SlashNode>,
    val contexts: List<ContextDefinition>,
)

internal data class OptionDefinition(
    val name: String,
    val description: LocalizedString,
    val type: OptionType,
    val required: Boolean,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val minValue: Number? = null,
    val maxValue: Number? = null,
    val channelTypes: Set<ChannelType> = emptySet(),
    val choices: List<CommandChoice<*>> = emptyList(),
    val autocomplete: (suspend AutocompleteScope.() -> List<CommandChoice<*>>)? = null,
)
