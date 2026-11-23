package de.mineking.discord.menu.runtime

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.message.menuComponentIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback

/** Uses only interaction-provided snapshots. Cancel the caller's scope at bot shutdown. */
class MenuListener(
    private val runtime: MenuRuntime,
    private val scope: CoroutineScope,
) : ListenerAdapter() {
    private val transport = MenuTransport()
    private val locks = Array(256) { Mutex() }
    private fun lock(id: Long) = locks[(id.hashCode() and Int.MAX_VALUE) % locks.size]

    override fun onGenericComponentInteractionCreate(event: GenericComponentInteractionCreateEvent) {
        val ids = event.message.menuComponentIds()
        if (ids.none { runtime.codec.isMenuComponent(it.customId) }) return
        scope.launch {
            var deferredReply: Defer.Reply? = null
            safely(event, { deferredReply != null }) {
                val message = event.message
                transport.requireBotMessage(message, event.jda.selfUser.idLong)
                val context = MenuContext(event, event.jda, messageId = message.idLong)
                val defer = runtime.deferral(ids, event.componentId)
                deferredReply = transport.acknowledge(event, message, defer)
                lock(message.idLong).withLock {
                    val result = runtime.handleStreaming(ids, event.componentId, context) { update ->
                        transport.respond(event, message, update, deferredReply)
                    }
                    transport.respond(event, message, result, deferredReply)
                }
            }
        }
    }

    override fun onModalInteraction(event: ModalInteractionEvent) {
        if (!runtime.codec.isMenuModal(event.modalId)) return
        scope.launch {
            var deferredReply: Defer.Reply? = null
            safely(event, { deferredReply != null }) {
                val source = event.message
                val fields = event.values.map { ComponentId(it.uniqueId, it.customId) }
                val defer = runtime.deferral(event.modalId, fields)
                deferredReply = transport.acknowledge(event, source, defer)
                lock(source?.idLong ?: event.idLong).withLock {
                    val result = runtime.handleModalStreaming(
                        event.modalId,
                        MenuContext(event, event.jda, messageId = source?.idLong),
                    ) { update -> transport.respond(event, source, update, deferredReply) }
                    transport.respond(event, source, result, deferredReply)
                }
            }
        }
    }

    private suspend fun safely(
        event: IReplyCallback,
        deferredReply: () -> Boolean = {
            false
        },
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = when (event) {
                is GenericComponentInteractionCreateEvent -> event.message
                is ModalInteractionEvent -> event.message
                else -> null
            }
            val menuId = runCatching {
                if (event is ModalInteractionEvent) {
                    runtime.codec.decodeModal(event.modalId, event.values.map { ComponentId(it.uniqueId, it.customId) }).snapshot.menuId
                } else {
                    message?.let { runtime.codec.decode(it.menuComponentIds()).menuId }
                }
            }.getOrNull()
            runtime.reportError(
                e,
                MenuContext(event, event.jda, messageId = message?.idLong),
                channel = event.messageChannel,
                menuId = menuId,
                completeDeferredReply = deferredReply(),
            )
        }
    }
}
