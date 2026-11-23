package de.mineking.discord.menu.message.components

import de.mineking.discord.menu.components.ComponentScope
import net.dv8tion.jda.api.components.filedisplay.FileDisplay
import net.dv8tion.jda.api.components.mediagallery.MediaGallery
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem
import net.dv8tion.jda.api.components.thumbnail.Thumbnail
import net.dv8tion.jda.api.utils.FileUpload

fun ComponentScope<MediaGallery>.mediaGallery(vararg items: MediaGalleryItem) = component(
    MediaGallery.of(items.toList()),
)

fun ComponentScope<FileDisplay>.fileDisplay(fileName: String, spoiler: Boolean = false) =
    component(FileDisplay.fromFileName(fileName).withSpoiler(spoiler))

fun ComponentScope<FileDisplay>.fileDisplay(file: FileUpload, spoiler: Boolean = false) =
    component(FileDisplay.fromFile(file).withSpoiler(spoiler))

fun mediaGalleryItem(url: String, description: String? = null, spoiler: Boolean = false): MediaGalleryItem =
    MediaGalleryItem.fromUrl(
        url,
    ).withSpoiler(spoiler).let {
        if (description == null) {
            it
        } else {
            it.withDescription(description)
        }
    }

fun mediaGalleryItem(file: FileUpload, description: String? = null, spoiler: Boolean = false): MediaGalleryItem =
    MediaGalleryItem.fromFile(
        file,
    ).withSpoiler(spoiler).let {
        if (description == null) {
            it
        } else {
            it.withDescription(description)
        }
    }

fun ComponentScope<Thumbnail>.thumbnail(url: String, description: String? = null, spoiler: Boolean = false) = component(
    Thumbnail.fromUrl(
        url,
    ).withSpoiler(spoiler).let {
        if (description == null) {
            it
        } else {
            it.withDescription(description)
        }
    },
)

fun ComponentScope<Thumbnail>.thumbnail(file: FileUpload, description: String? = null, spoiler: Boolean = false) =
    component(
        Thumbnail.fromFile(
            file,
        ).withSpoiler(spoiler).let {
            if (description == null) {
                it
            } else {
                it.withDescription(description)
            }
        },
    )
