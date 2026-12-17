package de.mineking.discord.menu.message.components

import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.runtime.MenuPhase
import net.dv8tion.jda.api.components.filedisplay.FileDisplay
import net.dv8tion.jda.api.components.mediagallery.MediaGallery
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem
import net.dv8tion.jda.api.components.thumbnail.Thumbnail
import net.dv8tion.jda.api.utils.FileUpload

@MenuDsl
class MediaGalleryScope internal constructor(parent: DeclarationScope) : DeclarationScope by parent {
    private val items = mutableListOf<MediaGalleryItem>()

    fun item(item: MediaGalleryItem) {
        items += item
    }

    fun item(url: String, description: String? = null, spoiler: Boolean = false) {
        items += MediaGalleryItem.fromUrl(url)
            .withDescription(description)
            .withSpoiler(spoiler)
    }

    fun item(file: FileUpload, description: String? = null, spoiler: Boolean = false) {
        items += MediaGalleryItem.fromFile(file)
            .withDescription(description)
            .withSpoiler(spoiler)
    }

    internal fun build() = MediaGallery.of(items)
}

suspend fun ComponentScope<MediaGallery>.mediaGallery(content: suspend MediaGalleryScope.() -> Unit) {
    if (phase != MenuPhase.Render) return

    val scope = MediaGalleryScope(this)
    scope.content()
    component(scope.build())
}

fun ComponentScope<FileDisplay>.fileDisplay(fileName: String, spoiler: Boolean = false) {
    component(FileDisplay.fromFileName(fileName).withSpoiler(spoiler))
}

fun ComponentScope<FileDisplay>.fileDisplay(file: FileUpload, spoiler: Boolean = false) {
    component(FileDisplay.fromFile(file).withSpoiler(spoiler))
}

fun ComponentScope<Thumbnail>.thumbnail(
    url: String,
    description: String? = null,
    size: Thumbnail.Size = Thumbnail.Size.LARGE_RESPONSIVE,
    spoiler: Boolean = false,
) {
    component(
        Thumbnail.fromUrl(url)
            .withDescription(description)
            .withSize(size)
            .withSpoiler(spoiler),
    )
}

fun ComponentScope<Thumbnail>.thumbnail(
    file: FileUpload,
    description: String? = null,
    size: Thumbnail.Size = Thumbnail.Size.LARGE_RESPONSIVE,
    spoiler: Boolean = false,
) {
    component(
        Thumbnail.fromFile(file)
            .withDescription(description)
            .withSize(size)
            .withSpoiler(spoiler),
    )
}
