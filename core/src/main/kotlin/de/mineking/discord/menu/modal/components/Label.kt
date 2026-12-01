package de.mineking.discord.menu.modal.components

import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.appendLayout
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.label.LabelChildComponent

/** Composes one labeled component and forwards its result, including typed field handles. */
suspend fun <R> ComponentScope<Label>.label(
    label: String,
    description: String? = null,
    content: suspend ModalComponentScope<LabelChildComponent>.() -> R,
): R {
    val (children, result) = collectModalResult(content)
    appendLayout(children.nodes) {
        require(it.size == 1) { "A label requires exactly one child component" }
        Label.of(label, description, it.single())
    }
    return result
}
