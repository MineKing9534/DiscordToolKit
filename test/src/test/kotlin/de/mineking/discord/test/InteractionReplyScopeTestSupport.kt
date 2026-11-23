package de.mineking.discord.test

import de.mineking.discord.interaction.InteractionReplyScope
import net.dv8tion.jda.api.utils.messages.MessageCreateData

internal suspend fun InteractionReplyScope<*>.replySharedText(content: String, ephemeral: Boolean? = null) =
    reply(content, ephemeral)

internal suspend fun InteractionReplyScope<*>.replySharedMessage(message: MessageCreateData, ephemeral: Boolean? = null) =
    reply(message, ephemeral)
