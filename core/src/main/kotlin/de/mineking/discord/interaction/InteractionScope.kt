package de.mineking.discord.interaction

import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.interactions.Interaction

/** Common interaction context exposed by command and menu scopes. */
interface InteractionScope<out I : Interaction?> {
    val interaction: I
    val jda: JDA

    fun requireInteraction(): Interaction = checkNotNull(interaction) { "This scope has no interaction" }
}
