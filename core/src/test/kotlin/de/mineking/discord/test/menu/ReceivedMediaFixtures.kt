package de.mineking.discord.test.menu

import net.dv8tion.jda.api.components.MessageTopLevelComponent
import net.dv8tion.jda.api.components.container.Container
import net.dv8tion.jda.api.components.mediagallery.MediaGallery
import net.dv8tion.jda.api.components.section.Section
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.utils.data.DataObject
import net.dv8tion.jda.internal.components.mediagallery.MediaGalleryItemImpl
import net.dv8tion.jda.internal.components.thumbnail.ThumbnailImpl

/** Received media must carry resolved attachment metadata to exercise JDA's implicit uploads. */
internal fun receivedMediaComponents(): List<MessageTopLevelComponent> {
    val thumbnail = ThumbnailImpl(
        DataObject.empty().put("id", 11).put("media", receivedMedia(101, "avatar.png"))
            .put("description", "Avatar").put("spoiler", true),
    )
    val item = MediaGalleryItemImpl(
        DataObject.empty().put("media", receivedMedia(102, "gallery.png"))
            .put("description", "Gallery").put("spoiler", true),
    )
    return listOf(
        Container.of(
            Section.of(thumbnail, TextDisplay.of("Details")),
            MediaGallery.of(item).withUniqueId(12),
        ).withUniqueId(14),
    )
}

private fun receivedMedia(id: Int, name: String): DataObject = DataObject.empty()
    .put("attachment_id", id.toString())
    .put("url", "https://cdn.example.invalid/attachments/1/$id/$name?ex=123")
    .put("proxy_url", "https://media.example.invalid/attachments/1/$id/$name?ex=123")

internal fun receivedMediaAttachments(): List<Message.Attachment> = listOf(
    "avatar.png",
    "gallery.png",
    "report.txt",
    "extra.txt",
).mapIndexed { index, name ->
    Message.Attachment(
        101L + index, "https://cdn.example.invalid/$name", "https://media.example.invalid/$name",
        name, null, null, 3, 0, 0, 0, false, null, 0.0, null, null,
    )
}
