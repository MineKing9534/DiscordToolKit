package de.mineking.discord.menu.modal.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.actionComponent
import de.mineking.discord.menu.components.resolveCountRange
import de.mineking.discord.menu.internal.ActionSource
import de.mineking.discord.menu.internal.ComponentAction
import net.dv8tion.jda.api.components.attachmentupload.AttachmentUpload
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

fun ComponentScope<AttachmentUpload>.attachmentUpload(
    action: Action<ModalInteractionEvent, List<Message.Attachment>>,
    range: ClosedRange<Int> = 1..1,
    required: Boolean = true,
) {
    actionAttachmentUpload(action.component(ActionSource.Attachments), range, required)
}

private fun ComponentScope<AttachmentUpload>.actionAttachmentUpload(
    action: ComponentAction,
    range: ClosedRange<Int>,
    required: Boolean,
) {
    val resolved = range.resolveCountRange(if (required) 1 else 0, AttachmentUpload.MAX_UPLOADS)
    actionComponent(action) { id, uniqueId ->
        AttachmentUpload.create(id)
            .setUniqueId(uniqueId)
            .setRequiredRange(resolved.first, resolved.last)
            .setRequired(required)
            .build()
    }
}
