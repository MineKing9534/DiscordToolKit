package de.mineking.discord.menu.runtime

import de.mineking.discord.await
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.retainSourceAttachments
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.interactions.callbacks.IMessageEditCallback
import net.dv8tion.jda.api.interactions.callbacks.IModalCallback
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback
import net.dv8tion.jda.api.utils.messages.MessageEditData

internal class MenuTransport {
    suspend fun acknowledge(event: IReplyCallback, source: Message?, defer: Defer): Defer.Reply? {
        when (defer) {
            Defer.None -> Unit
            Defer.Edit -> {
                val original = requireNotNull(source) { "There is no source message to defer editing" }
                requireBotMessage(original, event.jda.selfUser.idLong)
                (event as IMessageEditCallback).deferEdit().await()
            }
            is Defer.Reply -> {
                event.deferReply(defer.ephemeral).await()
                return defer
            }
        }
        return null
    }

    suspend fun respond(event: IReplyCallback, source: Message?, result: MenuResult, deferredReply: Defer.Reply?) {
        when (result) {
            is MenuResult.Updated -> {
                edit(event, source, result.message, deferredReply)
            }
            is MenuResult.ReplyModal -> {
                check(!event.isAcknowledged) { "Opening a modal must be the initial interaction response" }
                val callback = event as? IModalCallback ?: error("This interaction cannot open a modal")
                val original = result.updateOriginal?.let {
                    requireNotNull(source) { "There is no source message to replace" }.also { message ->
                        requireBotMessage(message, event.jda.selfUser.idLong)
                    }
                }
                callback.replyModal(result.modal).await()
                result.updateOriginal?.let { update ->
                    val message = checkNotNull(original)
                    event.hook.editMessageById(message.idLong, update.toEditData().retainSourceAttachments(message)).await()
                }
            }

            is MenuResult.ReplyMenu -> respondMenu(event, source, result, deferredReply)
            is MenuResult.ReplyMessage -> respondMessage(event, source, result, deferredReply)

            MenuResult.Unchanged -> {}
        }
    }

    private suspend fun respondMessage(
        event: IReplyCallback,
        source: Message?,
        result: MenuResult.ReplyMessage,
        deferredReply: Defer.Reply?,
    ) {
        result.ephemeral?.let { ephemeral ->
            if (deferredReply != null && event.isAcknowledged) {
                check(ephemeral == deferredReply.ephemeral) {
                    "Reply ephemeral status does not match the acknowledged reply"
                }
            }
        }
        result.message.use { message ->
            result.updateOriginal?.let { edit(event, source, it, deferredReply) }
            when {
                deferredReply != null -> event.hook.editOriginal(MessageEditData.fromCreateData(message)).await()
                event.isAcknowledged -> event.hook.sendMessage(message).setEphemeral(result.ephemeral ?: false).await()
                else -> event.reply(message).setEphemeral(result.ephemeral ?: false).await()
            }
        }
    }

    private suspend fun edit(event: IReplyCallback, source: Message?, message: RenderedMessage, deferredReply: Defer.Reply?) {
        val original = requireNotNull(source) { "There is no source message to replace" }
        requireBotMessage(original, event.jda.selfUser.idLong)
        val data = message.toEditData().retainSourceAttachments(original)
        if (deferredReply != null) {
            event.hook.editMessageById(original.idLong, data).await()
        } else if (event.isAcknowledged) {
            event.hook.editOriginal(data).await()
        } else {
            (event as IMessageEditCallback).editMessage(data).await()
        }
    }

    private suspend fun respondMenu(
        event: IReplyCallback,
        source: Message?,
        result: MenuResult.ReplyMenu,
        deferredReply: Defer.Reply?,
    ) {
        result.ephemeral?.let { ephemeral ->
            if (result.replace) {
                check(ephemeral == requireNotNull(source) { "There is no source message to replace" }.isEphemeral) {
                    "Cannot change the ephemeral status of an existing message"
                }
            } else if (deferredReply != null && event.isAcknowledged) {
                check(ephemeral == deferredReply.ephemeral) {
                    "Reply ephemeral status does not match the acknowledged reply"
                }
            }
        }
        result.updateOriginal?.let { edit(event, source, it, deferredReply) }
        if (result.replace) {
            edit(event, source, result.message, deferredReply)
        } else if (deferredReply != null) {
            event.hook.editOriginal(result.message.toEditData()).await()
        } else if (event.isAcknowledged) {
            event.hook.sendMessage(result.message.toCreateData()).setEphemeral(result.ephemeral ?: false).await()
        } else {
            event.reply(result.message.toCreateData()).setEphemeral(result.ephemeral ?: false).await()
        }
    }

    fun requireBotMessage(message: Message, botId: Long) {
        if (message.author.idLong != botId) throw InvalidMenuState("This message does not belong to this bot")
    }
}
