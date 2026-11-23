package de.mineking.discord.extensions.components

import de.mineking.discord.localization.LocalizationMessageGroup
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.modal.components.optionalTextInput
import de.mineking.discord.menu.modal.components.textInput
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

@LocalizationMessageGroup
interface TextInputLocalization<T> : LabelLocalization<T> {
    fun placeholder(): String
}

suspend fun ComponentScope<Label>.textInput(
    action: Action<ModalInteractionEvent, String>,
    localization: TextInputLocalization<*>,
    value: String? = null,
    style: TextInputStyle = TextInputStyle.SHORT,
    minLength: Int? = null,
    maxLength: Int? = null,
) {
    label(localization) {
        textInput(action, value, style, minLength, maxLength, localization.placeholder())
    }
}

suspend fun ComponentScope<Label>.optionalTextInput(
    action: Action<ModalInteractionEvent, String?>,
    localization: TextInputLocalization<*>,
    value: String? = null,
    style: TextInputStyle = TextInputStyle.SHORT,
    minLength: Int? = null,
    maxLength: Int? = null,
    required: Boolean = false,
) {
    label(localization) {
        optionalTextInput(action, value, style, minLength, maxLength, localization.placeholder(), required)
    }
}
