package de.mineking.discord.menu.message

import de.mineking.discord.DangerousDiscordToolKitApi
import de.mineking.discord.await
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.components.menuComponentIds
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.reportError
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel
import net.dv8tion.jda.api.interactions.InteractionHook
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback

/** Defers the interaction before running suspending initialization/rendering work. */
@DangerousDiscordToolKitApi("Prefer CommandScope / ActionScope functions")
suspend fun <I> IReplyCallback.replyMenu(
    menu: MessageMenu<I>,
    parameter: I,
    ephemeral: Boolean = false,
): InteractionHook {
    val runtime = menu.runtime
    val context = MenuContext(this, jda)
    try {
        if (!isAcknowledged) deferReply(ephemeral).await()
        val message = runtime.create(menu, parameter, context)
        hook.editOriginal(message.toEditData()).await()
    } catch (failure: Exception) {
        runtime.reportError(failure, context, messageChannel, menu.id, completeDeferredReply = true)
        throw failure
    }
    return hook
}

@DangerousDiscordToolKitApi("Prefer CommandScope / ActionScope functions")
suspend fun IReplyCallback.replyMenu(menu: MessageMenu<Unit>, ephemeral: Boolean = false): InteractionHook =
    replyMenu(menu, Unit, ephemeral)

suspend fun <I> MessageChannel.sendMenu(menu: MessageMenu<I>, parameter: I): Message {
    val runtime = menu.runtime
    val context = MenuContext(null, jda, channelId = idLong)
    try {
        val message = runtime.create(menu, parameter, context)
        return sendMessage(message.toCreateData()).await()
    } catch (failure: Exception) {
        runtime.reportError(failure, context, this, menu.id)
        throw failure
    }
}

suspend fun MessageChannel.sendMenu(menu: MessageMenu<Unit>): Message = sendMenu(menu, Unit)

internal fun Message.menuComponentIds(): List<ComponentId> = componentTree.menuComponentIds()
