package de.mineking.discord.menu

import de.mineking.discord.menu.runtime.MenuContext
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.utils.messages.MessageEditData

/**
 * Creates a temporary source-message edit while a message-menu interaction is being handled.
 * Returning null leaves the source message unchanged.
 */
fun interface PendingRenderPolicy {
    suspend fun createPendingMessage(context: MenuContext, source: Message): MessageEditData?
}
