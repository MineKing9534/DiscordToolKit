package de.mineking.discord.menu.modal.components

import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.append
import de.mineking.discord.menu.components.compositeNode
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.label.LabelChildComponent

/** Composes one labeled component and forwards its result, including typed field handles. */
suspend fun <R> ComponentScope<Label>.label(
    label: String,
    description: String? = null,
    content: suspend ModalComponentScope<LabelChildComponent>.() -> R,
): R {
    val (children, result) = collectModalResult(content)
    append(
        compositeNode(children.nodes) { ids ->
            require(children.nodes.size == 1) { "A label requires exactly one child component" }
            Label.of(label, description, children.nodes.single().build(ids))
        },
    )
    return result
}
