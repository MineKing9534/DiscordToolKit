package de.mineking.discord.extensions.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.localization.LocalizationMessageGroup
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.modal.components.checkboxField
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroup
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroupOption
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

/** A checkbox that must be selected, backed by a single-option group with a required range of 1..1. */
@OptIn(InternalDiscordToolKitApi::class)
fun ComponentScope<CheckboxGroup>.requiredCheckbox(
    action: Action<ModalInteractionEvent, Boolean> = Action.none(),
    label: String,
    checked: Boolean = false,
    description: String? = null,
) = checkboxField(
    action,
    options = listOf(CheckboxGroupOption.of(label, "checked", description, checked)),
    range = 1..1,
    required = true,
)

@LocalizationMessageGroup
interface RequiredCheckboxLocalization<T> : LabelLocalization<T> {
    fun checkboxLabel(): String
}

suspend fun ComponentScope<Label>.requiredCheckbox(
    action: Action<ModalInteractionEvent, Boolean> = Action.none(),
    localization: RequiredCheckboxLocalization<*>,
    checked: Boolean = false,
) = label(localization) {
    requiredCheckbox(action, localization.checkboxLabel(), checked)
}
