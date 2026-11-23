package de.mineking.discord.menu.message.components

import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.append
import de.mineking.discord.menu.components.compositeNode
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
    append(
        compositeNode(children.nodes) { ids ->
            ActionRow.of(children.nodes.map { it.build(ids) })
        },
    )
    return result
}

/** Adds a container and returns the content block's result. */
suspend fun <R> ComponentScope<Container>.container(
    accentColor: Int? = null,
    spoiler: Boolean = false,
    content: suspend MessageComponentScope<ContainerChildComponent>.() -> R,
): R {
    val (children, result) = collectMessage(content)
    append(
        compositeNode(children.nodes) { ids ->
            Container.of(children.nodes.map { it.build(ids) })
                .withAccentColor(accentColor)
                .withSpoiler(spoiler)
        },
    )
    return result
}

/** Adds a section and returns the main content block's result; [accessory] remains component-only. */
suspend fun <R> ComponentScope<Section>.section(
    accessory: suspend MessageComponentScope<SectionAccessoryComponent>.() -> Unit,
    content: suspend MessageComponentScope<SectionContentComponent>.() -> R,
): R {
    val (accessoryScope, _) = collectMessage(accessory)
    val (contentScope, result) = collectMessage(content)
    append(
        compositeNode(contentScope.nodes + accessoryScope.nodes) { ids ->
            require(accessoryScope.nodes.size == 1) { "A section requires exactly one accessory" }
            val builtContent = contentScope.nodes.map { it.build(ids) }
            val builtAccessory = accessoryScope.nodes.single().build(ids)
            Section.of(builtAccessory, builtContent)
        },
    )
    return result
}

fun ComponentScope<Separator>.separator(spacing: Separator.Spacing = Separator.Spacing.SMALL, invisible: Boolean = false) =
    component(Separator.create(!invisible, spacing))
