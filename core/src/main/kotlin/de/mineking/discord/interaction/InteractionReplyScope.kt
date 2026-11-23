package de.mineking.discord.interaction

import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.interactions.Interaction
import net.dv8tion.jda.api.utils.messages.MessageCreateData

/** A framework-managed interaction scope that can send text or a JDA message payload.
 *
 * Passing a message payload transfers ownership to the scope, which closes it after sending. Menu actions
 * retain the payload until the callback finishes and the listener sends it.
 */
interface InteractionReplyScope<out I : Interaction?> : InteractionScope<I> {
    override val jda: JDA
    override val interaction: I
    override fun requireInteraction() = checkNotNull(interaction)

    suspend fun reply(content: String, ephemeral: Boolean? = null)

    suspend fun reply(message: MessageCreateData, ephemeral: Boolean? = null)
}
