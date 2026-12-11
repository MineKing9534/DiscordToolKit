package de.mineking.discord.menu.modal.components

import de.mineking.discord.DiscordColor
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.actionComponent
import de.mineking.discord.menu.internal.ActionSource
import net.dv8tion.jda.api.components.colorpicker.ColorPicker
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

fun ComponentScope<ColorPicker>.colorPicker(
    action: Action<ModalInteractionEvent, DiscordColor>,
    value: DiscordColor? = null,
) = actionColorPicker(action.component(ActionSource.Color), value)

fun ComponentScope<ColorPicker>.optionalColorPicker(
    action: Action<ModalInteractionEvent, DiscordColor?>,
    value: DiscordColor? = null,
    required: Boolean = false,
) = actionColorPicker(action.component(ActionSource.Color), value, required)

private fun ComponentScope<ColorPicker>.actionColorPicker(
    action: de.mineking.discord.menu.internal.ComponentAction,
    value: DiscordColor?,
    required: Boolean = true,
) = actionComponent(action) { id, uniqueId ->
    ColorPicker.of(id)
        .withUniqueId(uniqueId)
        .withDefault(value?.rgb)
        .withRequired(required)
}
