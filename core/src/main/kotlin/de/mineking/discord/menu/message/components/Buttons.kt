package de.mineking.discord.menu.message.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.ActionScope
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.actionComponent
import de.mineking.discord.menu.components.effectiveDisabled
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.message.MessageRenderScope
import de.mineking.discord.menu.modal.ModalRenderScope
import de.mineking.discord.menu.submenu
import de.mineking.discord.menu.submodal
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.buttons.ButtonStyle
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent

fun ComponentScope<Button>.button(
    action: Action<ButtonInteractionEvent, Unit>,
    label: String,
    emoji: Emoji? = null,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean? = null,
) {
    require(style != ButtonStyle.LINK && style != ButtonStyle.PREMIUM) { "Use linkButton or premiumButton" }
    val resolvedDisabled = effectiveDisabled(disabled)
    actionComponent(action.component()) { id, uniqueId ->
        Button.of(style, id, label, emoji)
            .withUniqueId(uniqueId)
            .withEmoji(emoji)
            .withDisabled(resolvedDisabled)
    }
}

fun ComponentScope<Button>.linkButton(
    url: String,
    label: String,
    emoji: Emoji? = null,
    disabled: Boolean? = null,
) = component(
    Button.link(url, label)
        .withEmoji(emoji)
        .withDisabled(effectiveDisabled(disabled)),
)

fun <I> ComponentScope<Button>.switchMenuButton(
    menu: MessageMenu<I>,
    label: String,
    emoji: Emoji? = null,
    defer: Defer,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean? = null,
    initial: ActionScope<ButtonInteractionEvent>.() -> I,
) {
    button(
        action<_, _>(menu.id.replace("%", "%25").replace("/", "%2F"), defer = defer) {
            if (defer is Defer.Reply) {
                replyMenu(menu, initial())
            } else {
                replaceMenu(menu, initial())
            }
        },
        label = label,
        emoji = emoji,
        style = style,
        disabled = disabled,
    )
}

fun ComponentScope<Button>.switchMenuButton(
    menu: MessageMenu<Unit>,
    label: String,
    emoji: Emoji? = null,
    defer: Defer,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean? = null,
) {
    switchMenuButton(menu, label, emoji, defer, style, disabled) {}
}

fun <I> MessageComponentScope<Button>.menuButton(
    key: String,
    label: String,
    emoji: Emoji? = null,
    defer: Defer,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean? = null,
    initial: ActionScope<ButtonInteractionEvent>.() -> I,
    body: suspend MessageRenderScope<I>.(Action<GenericInteractionCreateEvent, Unit>) -> Unit,
) {
    val menu = submenu<I>(key) {
        val back = action("__back") {
            replaceParent()
        }
        body(back)
    }

    switchMenuButton(menu, label, emoji, defer, style, disabled, initial)
}

fun MessageComponentScope<Button>.menuButton(
    key: String,
    label: String,
    emoji: Emoji? = null,
    defer: Defer,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean? = null,
    body: suspend MessageRenderScope<Unit>.(Action<GenericInteractionCreateEvent, Unit>) -> Unit,
) {
    menuButton(key, label, emoji, defer, style, disabled, initial = {}, body)
}

fun <I> MessageComponentScope<Button>.modalButton(
    key: String,
    label: String,
    emoji: Emoji? = null,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean? = null,
    defer: Defer = Defer.Edit,
    initial: ActionScope<ButtonInteractionEvent>.() -> I,
    body: suspend ModalRenderScope<I>.() -> Unit,
) {
    val modal = submodal<I>(key, defer = defer) {
        body()
        onSubmit {
            if (!hasReply) {
                if (defer is Defer.Reply) {
                    replyParent()
                } else {
                    replaceParent()
                }
            }
        }
    }

    button(
        action<_, _>(key, defer = Defer.None) {
            replyModal(modal, initial())
        },
        label = label,
        emoji = emoji,
        style = style,
        disabled = disabled,
    )
}

fun MessageComponentScope<Button>.modalButton(
    key: String,
    label: String,
    emoji: Emoji? = null,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    disabled: Boolean? = null,
    defer: Defer = Defer.Edit,
    body: suspend ModalRenderScope<Unit>.() -> Unit,
) {
    modalButton(key, label, emoji, style, disabled, defer, initial = {}, body = body)
}
