package de.mineking.discord.menu.message.components

import de.mineking.discord.DiscordColor
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.append
import de.mineking.discord.menu.components.appendLayout
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.actionrow.ActionRowChildComponent
import net.dv8tion.jda.api.components.container.Container
import net.dv8tion.jda.api.components.container.ContainerChildComponent
import net.dv8tion.jda.api.components.section.Section
import net.dv8tion.jda.api.components.section.SectionAccessoryComponent
import net.dv8tion.jda.api.components.section.SectionContentComponent
import net.dv8tion.jda.api.components.separator.Separator

/** Adds an action row and returns the content block's result. */
suspend fun <R> ComponentScope<ActionRow>.actionRow(
    content: suspend MessageComponentScope<ActionRowChildComponent>.() -> R,
): R {
    val (children, result) = collectMessage(content)
    appendLayout(children.nodes) { ActionRow.of(it) }
    return result
}

/** Adds a container and returns the content block's result. */
suspend fun <R> ComponentScope<Container>.container(
    accentColor: DiscordColor? = null,
    spoiler: Boolean = false,
    content: suspend MessageComponentScope<ContainerChildComponent>.() -> R,
): R {
    val (children, result) = collectMessage(content)
    appendLayout(children.nodes) {
        Container.of(it)
            .withAccentColor(accentColor?.rgb)
            .withSpoiler(spoiler)
    }
    return result
}

/** Adds a section and returns the main content block's result; [accessory] remains component-only. */
suspend fun <R> ComponentScope<Section>.section(
    accessory: suspend MessageComponentScope<SectionAccessoryComponent>.() -> Unit,
    content: suspend MessageComponentScope<SectionContentComponent>.() -> R,
): R {
    val (accessoryScope, _) = collectMessage(accessory)
    val (contentScope, result) = collectMessage(content)

    val contentCount = contentScope.nodes.size
    append(contentScope.nodes + accessoryScope.nodes) { children ->
        require(accessoryScope.nodes.size == 1) { "A section requires exactly one accessory" }
        val builtContent = children.take(contentCount).map { it as SectionContentComponent }
        Section.of(children.last() as SectionAccessoryComponent, builtContent)
    }
    return result
}

fun ComponentScope<Separator>.separator(
    spacing: Separator.Spacing = Separator.Spacing.SMALL,
    invisible: Boolean = false,
) {
    component(Separator.create(!invisible, spacing))
}
