package de.mineking.discord.menu.runtime

import de.mineking.discord.await
import de.mineking.discord.menu.PendingRenderPolicy
import de.mineking.discord.menu.message.retainSourceAttachments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent
import net.dv8tion.jda.api.utils.messages.MessageEditData
import kotlin.time.Duration.Companion.milliseconds

internal class PendingRenderState(
    private val event: GenericComponentInteractionCreateEvent,
    private val source: Message,
    private val restore: MessageEditData,
) {
    private var pendingApplied = false
    private var sourceUpdated = false

    suspend fun acknowledge(context: MenuContext, policy: PendingRenderPolicy) = coroutineScope {
        val prepared = async { policy.createPendingMessage(context, source)?.retainSourceAttachments(source) }
        // A custom suspending policy must not hold up the interaction acknowledgement.
        val ready = withTimeoutOrNull(100.milliseconds) {
            prepared.await()
            true
        } ?: false
        val initial = if (ready) prepared.await() else null
        if (initial != null) {
            event.editMessage(initial).await()
            pendingApplied = true
        } else {
            event.deferEdit().await()
            prepared.await()?.let { pending ->
                event.hook.editMessageById(source.idLong, pending).await()
                pendingApplied = true
            }
        }
    }

    suspend fun apply(context: MenuContext, policy: PendingRenderPolicy?) {
        if (policy == null) return
        val pending = policy.createPendingMessage(context, source)?.retainSourceAttachments(source) ?: return
        event.hook.editMessageById(source.idLong, pending).await()
        pendingApplied = true
    }

    fun recordSourceUpdate(result: MenuResult) {
        if (result.updatesSource()) sourceUpdated = true
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun run(beforeRestore: suspend () -> Unit = {}, block: suspend () -> Unit) {
        val primaryFailure = try {
            block()
            null
        } catch (failure: Throwable) {
            failure
        }

        try {
            beforeRestore()
            restoreIfNeeded()
        } catch (cancellation: CancellationException) {
            if (primaryFailure != null) cancellation.addSuppressed(primaryFailure)
            throw cancellation
        } catch (restoreFailure: Throwable) {
            if (primaryFailure == null) throw restoreFailure
            primaryFailure.addSuppressed(restoreFailure)
        }

        if (primaryFailure != null) throw primaryFailure
    }

    private suspend fun restoreIfNeeded() {
        if (!pendingApplied || sourceUpdated) return
        event.hook.editMessageById(source.idLong, restore.retainSourceAttachments(source)).await()
    }
}

internal fun MenuResult.updatesSource(): Boolean = when (this) {
    is MenuResult.Updated -> true
    is MenuResult.ReplyModal -> updateOriginal != null
    is MenuResult.ReplyMenu -> replace || updateOriginal != null
    is MenuResult.ReplyMessage -> updateOriginal != null
    is MenuResult.Unchanged -> false
}
