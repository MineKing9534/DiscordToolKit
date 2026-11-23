package de.mineking.discord.command

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.internal.compiled.checkedInt
import de.mineking.discord.command.internal.declaration.CommandSettingsBuilder
import de.mineking.discord.command.internal.declaration.OptionDefinition
import de.mineking.discord.command.internal.declaration.SlashLeaf
import de.mineking.discord.command.internal.declaration.frozen
import de.mineking.discord.command.internal.declaration.frozenSet
import de.mineking.discord.command.internal.declaration.integerOptionDefinition
import de.mineking.discord.command.internal.declaration.longOptionDefinition
import de.mineking.discord.command.internal.declaration.numberOptionDefinition
import de.mineking.discord.command.internal.declaration.stringOptionDefinition
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.command.option.IntegerOptionBuilder
import de.mineking.discord.command.option.LongOptionBuilder
import de.mineking.discord.command.option.NumberOptionBuilder
import de.mineking.discord.command.option.OptionRequirement
import de.mineking.discord.command.option.StringOptionBuilder
import de.mineking.discord.command.runtime.SlashCommandScope
import net.dv8tion.jda.api.entities.IMentionable
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.entities.Role
import net.dv8tion.jda.api.entities.User
import net.dv8tion.jda.api.entities.channel.ChannelType
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel
import net.dv8tion.jda.api.entities.channel.unions.GuildChannelUnion
import net.dv8tion.jda.api.interactions.commands.OptionMapping
import net.dv8tion.jda.api.interactions.commands.OptionType

@CommandDsl
class SlashCommandBuilder internal constructor(
    private val settings: CommandSettingsBuilder = CommandSettingsBuilder(),
) : CommandSettingsScope by settings {
    private val lifetime = settings.lifetime
    private val owner = Any()
    private val options = mutableListOf<OptionDefinition>()
    private var handler: (suspend SlashCommandScope.() -> Unit)? = null
    private var replyMode: ReplyMode = ReplyMode.Manual

    fun execute(replyMode: ReplyMode = ReplyMode.Manual, handler: suspend SlashCommandScope.() -> Unit) {
        lifetime.checkOpen()
        check(this.handler == null) { "A slash command must have exactly one handler" }
        this.replyMode = replyMode
        this.handler = handler
    }

    internal fun finish(name: String, description: LocalizedString): SlashLeaf {
        lifetime.close()
        return SlashLeaf(
            name,
            description,
            owner,
            frozen(options),
            replyMode,
            requireNotNull(handler) { "Command '$name' has no handler" },
            settings.snapshot(),
        )
    }

    private fun <V : Any, T> option(
        definition: OptionDefinition,
        requirement: OptionRequirement<V, T>,
        decoder: (OptionMapping) -> V,
    ): CommandOption<T> {
        lifetime.checkOpen()
        require(options.none { it.name == definition.name }) { "Duplicate option '${definition.name}'" }
        options += definition
        return CommandOption(owner, definition) { scope, mapping ->
            requirement.resolve(mapping?.let(decoder), definition.name, scope)
        }
    }

    fun <T> stringOption(
        name: String,
        description: String,
        requirement: OptionRequirement<String, T>,
        configure: StringOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        stringOption(name, LocalizedString(description), requirement, configure)

    fun <T> stringOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<String, T>,
        configure: StringOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        option(stringOptionDefinition(lifetime, name, description, requirement.isRequired, configure), requirement) { it.asString }

    fun <T> integerOption(
        name: String,
        description: String,
        requirement: OptionRequirement<Int, T>,
        configure: IntegerOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        integerOption(name, LocalizedString(description), requirement, configure)

    fun <T> integerOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<Int, T>,
        configure: IntegerOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        option(integerOptionDefinition(lifetime, name, description, requirement.isRequired, configure), requirement) { it.checkedInt() }

    fun <T> longOption(
        name: String,
        description: String,
        requirement: OptionRequirement<Long, T>,
        configure: LongOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        longOption(name, LocalizedString(description), requirement, configure)

    fun <T> longOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<Long, T>,
        configure: LongOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        option(longOptionDefinition(lifetime, name, description, requirement.isRequired, configure), requirement) { it.asLong }

    fun <T> numberOption(
        name: String,
        description: String,
        requirement: OptionRequirement<Double, T>,
        configure: NumberOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        numberOption(name, LocalizedString(description), requirement, configure)

    fun <T> numberOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<Double, T>,
        configure: NumberOptionBuilder.() -> Unit = {},
    ): CommandOption<T> =
        option(numberOptionDefinition(lifetime, name, description, requirement.isRequired, configure), requirement) { it.asDouble }

    fun <T> booleanOption(
        name: String,
        description: String,
        requirement: OptionRequirement<Boolean, T>,
    ): CommandOption<T> =
        booleanOption(name, LocalizedString(description), requirement)

    fun <T> booleanOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<Boolean, T>,
    ): CommandOption<T> =
        option(OptionDefinition(name, description, OptionType.BOOLEAN, requirement.isRequired), requirement) { it.asBoolean }

    fun <T> userOption(
        name: String,
        description: String,
        requirement: OptionRequirement<User, T>,
    ): CommandOption<T> =
        userOption(name, LocalizedString(description), requirement)

    fun <T> userOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<User, T>,
    ): CommandOption<T> =
        option(OptionDefinition(name, description, OptionType.USER, requirement.isRequired), requirement) { it.asUser }

    fun <T> roleOption(
        name: String,
        description: String,
        requirement: OptionRequirement<Role, T>,
    ): CommandOption<T> =
        roleOption(name, LocalizedString(description), requirement)

    fun <T> roleOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<Role, T>,
    ): CommandOption<T> =
        option(OptionDefinition(name, description, OptionType.ROLE, requirement.isRequired), requirement) { it.asRole }

    fun <T> mentionableOption(
        name: String,
        description: String,
        requirement: OptionRequirement<IMentionable, T>,
    ): CommandOption<T> =
        mentionableOption(name, LocalizedString(description), requirement)

    fun <T> mentionableOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<IMentionable, T>,
    ): CommandOption<T> =
        option(OptionDefinition(name, description, OptionType.MENTIONABLE, requirement.isRequired), requirement) { it.asMentionable }

    fun <T> attachmentOption(
        name: String,
        description: String,
        requirement: OptionRequirement<Message.Attachment, T>,
    ): CommandOption<T> =
        attachmentOption(name, LocalizedString(description), requirement)

    fun <T> attachmentOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<Message.Attachment, T>,
    ): CommandOption<T> =
        option(OptionDefinition(name, description, OptionType.ATTACHMENT, requirement.isRequired), requirement) { it.asAttachment }

    fun <T> channelOption(
        name: String,
        description: String,
        requirement: OptionRequirement<GuildChannelUnion, T>,
        vararg types: ChannelType,
    ): CommandOption<T> =
        channelOption(name, LocalizedString(description), requirement, *types)

    fun <T> channelOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<GuildChannelUnion, T>,
        vararg types: ChannelType,
    ): CommandOption<T> =
        option(
            OptionDefinition(name, description, OptionType.CHANNEL, requirement.isRequired, channelTypes = frozenSet(types.toList())),
            requirement,
        ) { it.asChannel }

    fun <T> textChannelOption(
        name: String,
        description: String,
        requirement: OptionRequirement<TextChannel, T>,
    ): CommandOption<T> =
        textChannelOption(name, LocalizedString(description), requirement)

    fun <T> textChannelOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<TextChannel, T>,
    ): CommandOption<T> =
        option(
            OptionDefinition(name, description, OptionType.CHANNEL, requirement.isRequired, channelTypes = setOf(ChannelType.TEXT)),
            requirement,
        ) { it.asChannel.asTextChannel() }

    fun <T> voiceChannelOption(
        name: String,
        description: String,
        requirement: OptionRequirement<VoiceChannel, T>,
    ): CommandOption<T> =
        voiceChannelOption(name, LocalizedString(description), requirement)

    fun <T> voiceChannelOption(
        name: String,
        description: LocalizedString,
        requirement: OptionRequirement<VoiceChannel, T>,
    ): CommandOption<T> =
        option(
            OptionDefinition(name, description, OptionType.CHANNEL, requirement.isRequired, channelTypes = setOf(ChannelType.VOICE)),
            requirement,
        ) { it.asChannel.asVoiceChannel() }
}
