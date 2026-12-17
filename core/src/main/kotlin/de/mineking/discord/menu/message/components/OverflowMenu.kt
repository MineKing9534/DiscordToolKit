package de.mineking.discord.menu.message.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.actionComponent
import de.mineking.discord.menu.components.appendLayout
import net.dv8tion.jda.api.components.menu.MenuActionItem
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenu
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroup
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroupChildComponent
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.events.interaction.component.MenuActionItemInteractionEvent

suspend fun <T> ComponentScope<OverflowMenu>.overflowMenu(content: suspend MessageComponentScope<OverflowMenuGroup>.() -> T): T {
    val (children, result) = collectMessage(content)

    appendLayout(children.nodes) {
        OverflowMenu.of(it)
    }

    return result
}

suspend fun <T> ComponentScope<OverflowMenuGroup>.group(
    label: String? = null,
    content: suspend MessageComponentScope<OverflowMenuGroupChildComponent>.() -> T,
): T {
    val (children, result) = collectMessage(content)

    appendLayout(children.nodes) {
        OverflowMenuGroup.of(label, it)
    }

    return result
}

fun ComponentScope<MenuActionItem>.item(
    action: Action<MenuActionItemInteractionEvent, Unit>,
    label: String,
    emoji: Emoji? = null,
    style: MenuActionItem.Style = MenuActionItem.Style.DEFAULT,
    description: String? = null,
    disabled: Boolean = false,
) {
    require(style != MenuActionItem.Style.LINK)
    actionComponent(action.component()) { id, uniqueId ->
        MenuActionItem.of(style, id, label, emoji, description)
            .withUniqueId(uniqueId)
            .withDisabled(disabled)
    }
}

fun ComponentScope<MenuActionItem>.linkItem(
    url: String,
    label: String,
    emoji: Emoji? = null,
    description: String? = null,
    disabled: Boolean = false,
) = component(
    MenuActionItem.of(MenuActionItem.Style.LINK, url, label, emoji, description)
        .withDisabled(disabled),
)
