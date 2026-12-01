package de.mineking.discord.menu.modal.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.actionComponent
import de.mineking.discord.menu.internal.ActionSource
import de.mineking.discord.menu.internal.ComponentAction
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

/** Routes text to an already-declared action; presentation may be conditional. */
fun ComponentScope<TextInput>.textInput(
    action: Action<ModalInteractionEvent, String>,
    value: String? = null,
    style: TextInputStyle = TextInputStyle.SHORT,
    minLength: Int? = null,
    maxLength: Int? = null,
    placeholder: String? = null,
) = actionTextInput(action.component(ActionSource.Text), value, style, true, minLength, maxLength, placeholder)

fun ComponentScope<TextInput>.optionalTextInput(
    action: Action<ModalInteractionEvent, String?>,
    value: String? = null,
    style: TextInputStyle = TextInputStyle.SHORT,
    minLength: Int? = null,
    maxLength: Int? = null,
    placeholder: String? = null,
    required: Boolean = false,
) = actionTextInput(action.component(ActionSource.OptionalText), value, style, required, minLength, maxLength, placeholder)

private fun ComponentScope<TextInput>.actionTextInput(
    action: ComponentAction,
    value: String?,
    style: TextInputStyle,
    required: Boolean,
    minLength: Int?,
    maxLength: Int?,
    placeholder: String?,
) = actionComponent(action) { id, uniqueId ->
    TextInput.create(id, style)
        .setUniqueId(uniqueId)
        .setRequired(required).apply {
            if (!value.isNullOrBlank()) setValue(value)
            if (minLength != null) setMinLength(minLength)
            if (maxLength != null) setMaxLength(maxLength)
            if (placeholder != null) setPlaceholder(placeholder)
        }.build()
}
