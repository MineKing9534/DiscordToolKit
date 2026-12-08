package de.mineking.discord.menu.message

import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.ResolvedMedia
import net.dv8tion.jda.api.components.filedisplay.FileDisplay
import net.dv8tion.jda.api.components.mediagallery.MediaGallery
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem
import net.dv8tion.jda.api.components.replacer.ComponentReplacer
import net.dv8tion.jda.api.components.thumbnail.Thumbnail
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.utils.AttachmentUpdate
import net.dv8tion.jda.api.utils.FileUpload
import net.dv8tion.jda.api.utils.messages.MessageEditBuilder
import net.dv8tion.jda.api.utils.messages.MessageEditData
import java.net.URI

/** Retain resolved images only when editing the message which already owns its attachments. */
internal fun MessageEditData.retainSourceAttachments(source: Message): MessageEditData {
    val sourceAttachments by lazy { source.mediaAttachments() }
    val retained = linkedMapOf<String, SourceAttachment>()

    fun reference(media: ResolvedMedia?): String? {
        val id = media?.attachmentId ?: return null
        val attachment = sourceAttachments[id] ?: return null
        retained[id] = attachment
        // Preserve the CDN URL: an upload-style attachment:// reference can fail to resolve
        // when there is no corresponding multipart upload.
        return media.url
    }

    val normalized = MessageComponentTree.of(components).replace(
        ComponentReplacer.of(Component::class.java, { true }) { component ->
            when (component) {
                is Thumbnail -> reference(component.resolvedMedia)?.let { url ->
                    val thumbnail = Thumbnail.fromUrl(url)
                        .withDescription(component.description)
                        .withSpoiler(component.isSpoiler)
                    if (component.uniqueId > 0) thumbnail.withUniqueId(component.uniqueId) else thumbnail
                } ?: component

                // File displays only support attachment:// URLs; keep JDA's paired upload.
                is FileDisplay -> component

                is MediaGallery -> component.withItems(
                    component.items.map { item ->
                        reference(item.resolvedMedia)?.let { url ->
                            MediaGalleryItem.fromUrl(url)
                                .withDescription(item.description)
                                .withSpoiler(item.isSpoiler)
                        } ?: item
                    },
                )

                else -> component
            }
        },
    )
    if (retained.isEmpty()) return this

    // Indirect uploads mask whether the attachment field was explicitly set. Probe without
    // components, using V1 only for this check because JDA rejects empty V2 component lists.
    val explicitAttachments = MessageEditBuilder.from(this)
        .setComponents(emptyList())
        .useComponentsV2(false)
        .build().toData().hasKey("attachments")
    // New uploads can replace unreferenced attachments with matching filenames. Referenced
    // old IDs must still be retained because their CDN URLs identify those exact attachments.
    val uploadNames = MessageEditData.createAllDistinctFiles(this.attachments, normalized.components)
        .filterIsInstance<FileUpload>().map { it.name }.toSet()
    val attachments = if (explicitAttachments) {
        this.attachments
    } else {
        sourceAttachments.values.filter { it.name !in uploadNames }.map { it.update }
    }
    val existingIds = attachments.filterIsInstance<AttachmentUpdate>().map { it.id }.toSet()
    val retainedFiles = retained.values.map { it.update }.filter { it.id !in existingIds }
    return MessageEditBuilder.from(this)
        .setComponents(normalized.components)
        .setAttachments((attachments + retainedFiles).distinct())
        .build()
}

private data class SourceAttachment(val name: String, val update: AttachmentUpdate)

private fun Message.mediaAttachments(): Map<String, SourceAttachment> {
    val result = attachments.associateTo(linkedMapOf()) {
        it.id to SourceAttachment(it.fileName, AttachmentUpdate.fromAttachment(it))
    }
    // Components V2 media may carry attachment IDs absent from the message attachment list.
    val tree = MessageComponentTree.of(components)
    val media = buildList {
        tree.findAll(Thumbnail::class.java).mapTo(this) { it.resolvedMedia }
        tree.findAll(FileDisplay::class.java).mapTo(this) { it.resolvedMedia }
        tree.findAll(MediaGallery::class.java).flatMapTo(this) { gallery -> gallery.items.map { it.resolvedMedia } }
    }
    for (item in media) {
        val id = item?.attachmentId ?: continue
        if (id in result) continue
        result[id] = SourceAttachment(URI(item.url).path.substringAfterLast('/'), AttachmentUpdate.fromAttachment(id))
    }
    return result
}
