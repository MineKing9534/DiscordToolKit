package de.mineking.discord.extensions.components

import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.SwitchEmojis
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.state.MutableState
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.buttons.ButtonStyle
import net.dv8tion.jda.api.entities.emoji.Emoji

fun DeclarationScope.toggleAction(state: MutableState<Boolean>) = action("toggle-${state.key.path}") {
    state.value = !state.value
}

fun ComponentScope<Button>.toggleButton(
    state: MutableState<Boolean>,
    label: String,
    emoji: Emoji? = null,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean = false,
) {
    button(
        action = toggleAction(state),
        label = label,
        emoji = emoji,
        style = style,
        disabled = disabled,
    )
}

context(context: DiscordToolKitContext<*>)
fun ComponentScope<Button>.neutralSwitch(
    state: MutableState<Boolean>,
    label: String = "",
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean = false,
) {
    toggleButton(
        state = state,
        label = label,
        emoji = when (state.value) {
            false -> context.emojis[SwitchEmojis.OffGray]
            true -> context.emojis[SwitchEmojis.OnBlue]
        },
        style = style,
        disabled = disabled,
    )
}

context(context: DiscordToolKitContext<*>)
fun ComponentScope<Button>.coloredSwitch(
    label: String = "",
    style: ButtonStyle = ButtonStyle.SECONDARY,
    state: MutableState<Boolean>,
    disabled: Boolean = false,
) {
    toggleButton(
        state = state,
        label = label,
        emoji = when (state.value) {
            false -> context.emojis[SwitchEmojis.OffRed]
            true -> context.emojis[SwitchEmojis.OnGreen]
        },
        style = style,
        disabled = disabled,
    )
}
