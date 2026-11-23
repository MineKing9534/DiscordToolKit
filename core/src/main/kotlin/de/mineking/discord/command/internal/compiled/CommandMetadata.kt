package de.mineking.discord.command.internal.compiled

import de.mineking.discord.command.internal.declaration.OptionDefinition
import de.mineking.discord.command.internal.declaration.RootSettings
import de.mineking.discord.command.internal.declaration.SlashLeaf
import net.dv8tion.jda.api.interactions.commands.Command
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.CommandData
import net.dv8tion.jda.api.interactions.commands.build.Commands
import net.dv8tion.jda.api.interactions.commands.build.OptionData
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData
import net.dv8tion.jda.api.interactions.commands.build.SubcommandGroupData

internal fun CompiledTarget.metadata(): List<CommandData> {
    val slash = roots.map { root ->
        val data = Commands.slash(root.node.name, root.node.description.defaultValue)
            .setDescriptionLocalizations(root.node.description.translations)
        if (root.node is SlashLeaf) {
            data.addOptions(root.node.options.sortedByDescending { it.required }.map(::optionData))
        } else {
            data.addSubcommands(root.direct.map(::subcommandData))
            data.addSubcommandGroups(
                root.groups.map { group ->
                    SubcommandGroupData(group.node.name, group.node.description.defaultValue)
                        .setDescriptionLocalizations(group.node.description.translations)
                        .addSubcommands(group.leaves.map(::subcommandData))
                },
            )
        }
        settings(data, root.node.overrides.resolve(definition.settings))
    }
    val contexts = definition.contexts.map {
        val data = when (it.type) {
            Command.Type.USER -> Commands.user(it.name.defaultValue)
            Command.Type.MESSAGE -> Commands.message(it.name.defaultValue)
            else -> error("Unexpected context command type")
        }.setNameLocalizations(it.name.translations)
        settings(data, it.overrides.resolve(definition.settings))
    }
    return slash + contexts
}

private fun settings(data: CommandData, settings: RootSettings): CommandData =
    data.setDefaultPermissions(settings.permissions)
        .setContexts(settings.contexts)
        .setIntegrationTypes(settings.integrations)
        .setNSFW(settings.nsfw)

private fun subcommandData(mount: CompiledCommand): SubcommandData {
    val leaf = requireNotNull(mount.slash)
    return SubcommandData(requireNotNull(mount.route.subcommand), leaf.description.defaultValue)
        .setDescriptionLocalizations(leaf.description.translations)
        .addOptions(leaf.options.sortedByDescending { it.required }.map(::optionData))
}

private fun optionData(option: OptionDefinition): OptionData {
    val data = OptionData(option.type, option.name, option.description.defaultValue, option.required)
        .setDescriptionLocalizations(option.description.translations)
    if (option.autocomplete != null) data.setAutoComplete(true)
    option.minLength?.let(data::setMinLength)
    option.maxLength?.let(data::setMaxLength)
    if (option.type == OptionType.INTEGER) {
        option.minValue?.let { data.setMinValue(it.toLong()) }
        option.maxValue?.let { data.setMaxValue(it.toLong()) }
    } else {
        option.minValue?.let { data.setMinValue(it.toDouble()) }
        option.maxValue?.let { data.setMaxValue(it.toDouble()) }
    }
    if (option.channelTypes.isNotEmpty()) data.setChannelTypes(option.channelTypes)
    if (option.choices.isNotEmpty()) data.addChoices(option.choices.map(::choiceData))
    return data
}
