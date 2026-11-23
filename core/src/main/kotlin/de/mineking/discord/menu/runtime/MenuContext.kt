package de.mineking.discord.menu.runtime

import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.interactions.Interaction

/** Message handling finds one action; modal handling reconstructs its ordered submission pipeline. */
enum class MenuPhase { Handle, Render }

/** Execution-local information. None of these objects are serialized. */
data class MenuContext(
    val interaction: Interaction?,
    val jda: JDA,
    val channelId: Long? = interaction?.channelIdLong,
    val messageId: Long? = null,
)
