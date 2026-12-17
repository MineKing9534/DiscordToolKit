package de.mineking.discord.menu.message.components

import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.appendLayout
import net.dv8tion.jda.api.components.collapsible.Collapsible
import net.dv8tion.jda.api.components.collapsible.CollapsibleItem
import net.dv8tion.jda.api.components.collapsible.CollapsibleItemChildComponent

suspend fun <T> ComponentScope<Collapsible>.collapsible(content: suspend MessageComponentScope<CollapsibleItem>.() -> T): T {
    val (children, result) = collectMessage(content)

    appendLayout(children.nodes) {
        Collapsible.of(it)
    }

    return result
}

suspend fun <T> ComponentScope<CollapsibleItem>.group(
    label: String,
    description: String? = null,
    expanded: Boolean = false,
    content: suspend MessageComponentScope<CollapsibleItemChildComponent>.() -> T,
): T {
    val (children, result) = collectMessage(content)

    appendLayout(children.nodes) {
        CollapsibleItem.of(label, description, expanded, it)
    }

    return result
}
