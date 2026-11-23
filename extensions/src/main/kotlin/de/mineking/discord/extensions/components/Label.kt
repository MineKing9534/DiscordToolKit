package de.mineking.discord.extensions.components

import de.mineking.discord.localization.LocalizationMessageGroup
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.modal.components.ModalComponentScope
import de.mineking.discord.menu.modal.components.label
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.label.LabelChildComponent

@LocalizationMessageGroup
interface LabelLocalization<T> {
    val parameter: T

    fun label(): String
    fun description(): String
}

suspend fun <R> ComponentScope<Label>.label(
    localization: LabelLocalization<*>,
    content: suspend ModalComponentScope<LabelChildComponent>.() -> R,
) = label(localization.label(), localization.description(), content)
