package de.mineking.discord.menu.modal

import de.mineking.discord.DangerousDiscordToolKitApi
import de.mineking.discord.await
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.reportError
import net.dv8tion.jda.api.interactions.callbacks.IModalCallback

/** Opening a modal must be the initial response; initialization and rendering are not deferred. */
@DangerousDiscordToolKitApi("Prefer CommandScope / ActionScope functions")
suspend fun <I> IModalCallback.replyModal(modal: ModalMenu<I>, initial: I) {
    val runtime = modal.runtime
    val context = MenuContext(this, jda)
    try {
        check(!isAcknowledged) { "Opening a modal must be the initial interaction response" }
        val rendered = runtime.create(modal, initial, context)
        replyModal(rendered).await()
    } catch (failure: Exception) {
        runtime.reportError(failure, context, messageChannel, modal.id)
        throw failure
    }
}

@DangerousDiscordToolKitApi("Prefer CommandScope / ActionScope functions")
suspend fun IModalCallback.replyModal(modal: ModalMenu<Unit>) = replyModal(modal, Unit)
