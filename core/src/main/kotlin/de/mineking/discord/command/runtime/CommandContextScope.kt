package de.mineking.discord.command.runtime

import de.mineking.discord.command.CommandRoute
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.interaction.InteractionScope
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.interactions.Interaction

/** Command identity and routing shared by option resolution and command execution scopes. */
interface CommandContextScope : InteractionScope<Interaction> {
    override val jda: JDA get() = interaction.jda

    val target: CommandTarget
    val logicalPath: String
    val route: CommandRoute
}
