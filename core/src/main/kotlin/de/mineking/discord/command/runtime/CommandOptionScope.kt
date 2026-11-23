package de.mineking.discord.command.runtime

import net.dv8tion.jda.api.interactions.commands.CommandInteractionPayload

/** Runtime context available while resolving or transforming a command option. */
interface CommandOptionScope : CommandContextScope {
    override val interaction: CommandInteractionPayload
}
