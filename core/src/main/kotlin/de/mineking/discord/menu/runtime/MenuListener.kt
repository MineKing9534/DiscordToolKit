package de.mineking.discord.menu.runtime

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.message.menuComponentIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback
import net.dv8tion.jda.api.utils.AttachmentUpdate
import net.dv8tion.jda.api.utils.messages.MessageEditBuilder

/** Uses only interaction-provided snapshots. Cancel the caller's scope at bot shutdown. */
class MenuListener(
    private val runtime: MenuRuntime,
    private val scope: CoroutineScope,
) : ListenerAdapter() {
    private val transport = MenuTransport()
    private val locks = Array(LOCK_STRIPE_COUNT) { Mutex() }

    private fun lock(id: Long) = locks[(id.hashCode() and Int.MAX_VALUE) % locks.size]

    override fun onGenericComponentInteractionCreate(event: GenericComponentInteractionCreateEvent) {
        scope.launch {
            var deferredReply: Defer.Reply? = null
            safely(event, { deferredReply != null }) {
                val ids = event.message.menuComponentIds()
                if (ids.none { runtime.codec.isMenuComponent(it.customId) }) return@safely
                handleComponent(event, ids, { deferredReply = it })
            }
        }
    }

    private suspend fun handleComponent(
        event: GenericComponentInteractionCreateEvent,
        ids: List<ComponentId>,
        recordDeferredReply: (Defer.Reply?) -> Unit,
    ) {
        val message = event.message
        transport.requireBotMessage(message, event.jda.selfUser.idLong)

        val context = MenuContext(event, event.jda, messageId = message.idLong)
        val (defer, initialPolicy) = runtime.componentResponsePlan(ids, event.componentId)
        val restore = MessageEditBuilder.fromMessage(message)
            .setAttachments(message.attachments.map { AttachmentUpdate.fromAttachment(it) })
            .build()
        val pending = PendingRenderState(event, message, restore)
        val mutex = lock(message.idLong)
        // Never send a pending edit over another interaction's in-flight source updates.
        val initiallyPending = initialPolicy != null && mutex.tryLock()
        try {
            coroutineScope {
                val acknowledgment = async(start = CoroutineStart.UNDISPATCHED) {
                    if (initiallyPending) {
                        pending.acknowledge(context, checkNotNull(initialPolicy))
                        null
                    } else {
                        transport.acknowledge(event, message, defer)
                    }
                }

                suspend fun handle() = handleLockedComponent(
                    event = event,
                    ids = ids,
                    context = context,
                    defer = defer,
                    awaitAcknowledgment = { acknowledgment.await().also(recordDeferredReply) },
                    pending = pending,
                    initiallyPending = initiallyPending,
                )
                if (initiallyPending) {
                    handle()
                } else {
                    mutex.withLock { handle() }
                }
            }
        } finally {
            if (initiallyPending) mutex.unlock()
        }
    }

    private suspend fun handleLockedComponent(
        event: GenericComponentInteractionCreateEvent,
        ids: List<ComponentId>,
        context: MenuContext,
        defer: Defer,
        awaitAcknowledgment: suspend () -> Defer.Reply?,
        pending: PendingRenderState,
        initiallyPending: Boolean,
    ) = coroutineScope {
        var pendingEdit: Deferred<Unit>? = null
        // Settle pending delivery before restoration, even if the action or rendering fails.
        pending.run(beforeRestore = { pendingEdit?.await() }) {
            var deferredReply: Defer.Reply? = null

            suspend fun respond(result: MenuResult) {
                if (result.updatesSource()) pendingEdit?.await()
                transport.respond(event, event.message, result, deferredReply)
                pending.recordSourceUpdate(result)
            }

            val result = runtime.handleStreaming(
                ids,
                event.componentId,
                context,
                beforeAction = { menu ->
                    if (defer != Defer.None && !initiallyPending) {
                        pendingEdit = async(start = CoroutineStart.UNDISPATCHED) {
                            pending.apply(context, menu.pendingRenderPolicy(runtime.pendingRenderPolicy))
                        }
                    }
                    deferredReply = awaitAcknowledgment()
                },
            ) { update -> respond(update) }

            deferredReply = awaitAcknowledgment()
            respond(result)
        }
    }

    override fun onModalInteraction(event: ModalInteractionEvent) {
        scope.launch {
            var deferredReply: Defer.Reply? = null
            safely(event, { deferredReply != null }) {
                if (!runtime.codec.isMenuModal(event.modalId)) return@safely
                handleModal(event) { deferredReply = it }
            }
        }
    }

    private suspend fun handleModal(
        event: ModalInteractionEvent,
        recordDeferredReply: (Defer.Reply?) -> Unit,
    ) {
        val source = event.message
        val fields = event.values.map { ComponentId(it.uniqueId, it.customId) }
        val defer = runtime.deferral(event.modalId, fields)
        val deferredReply = transport.acknowledge(event, source, defer)
        recordDeferredReply(deferredReply)

        lock(source?.idLong ?: event.idLong).withLock {
            val result = runtime.handleModalStreaming(
                event.modalId,
                MenuContext(event, event.jda, messageId = source?.idLong),
            ) { update -> transport.respond(event, source, update, deferredReply) }
            transport.respond(event, source, result, deferredReply)
        }
    }

    private suspend fun safely(
        event: IReplyCallback,
        deferredReply: () -> Boolean = { false },
        block: suspend () -> Unit,
    ) {
        @Suppress("TooGenericExceptionCaught")
        try {
            block()
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            val message = sourceMessage(event)
            val menuId = decodeMenuId(event, message)
            runtime.reportError(
                failure,
                MenuContext(event, event.jda, messageId = message?.idLong),
                channel = event.messageChannel,
                menuId = menuId,
                completeDeferredReply = deferredReply(),
            )
        }
    }

    private fun sourceMessage(event: IReplyCallback): Message? = when (event) {
        is GenericComponentInteractionCreateEvent -> event.message
        is ModalInteractionEvent -> event.message
        else -> null
    }

    private fun decodeMenuId(event: IReplyCallback, message: Message?): String? = runCatching {
        when (event) {
            is ModalInteractionEvent -> runtime.codec.decodeModal(
                event.modalId,
                event.values.map { ComponentId(it.uniqueId, it.customId) },
            ).snapshot.menuId
            else -> message?.let { runtime.codec.decode(it.menuComponentIds()).menuId }
        }
    }.getOrNull()

    private companion object {
        const val LOCK_STRIPE_COUNT = 256
    }
}
