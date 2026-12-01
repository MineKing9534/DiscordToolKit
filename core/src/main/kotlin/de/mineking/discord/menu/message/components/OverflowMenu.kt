package de.mineking.discord.menu.message.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.actionComponent
import de.mineking.discord.menu.components.appendLayout
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.menu.MenuActionItem
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenu
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroup
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroupChildComponent
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroupChildComponentUnion
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.events.interaction.component.MenuActionItemInteractionEvent
import net.dv8tion.jda.internal.components.utils.ComponentsUtil
import net.dv8tion.jda.internal.utils.Helpers

interface OverflowMenuGroupComponent : OverflowMenuGroup, Component {
    override fun withLabel(label: String?): OverflowMenuGroupComponent

    override fun withComponents(components: Collection<OverflowMenuGroupChildComponent>): OverflowMenuGroupComponent
    override fun withComponents(
        component: OverflowMenuGroupChildComponent,
        vararg components: OverflowMenuGroupChildComponent,
    ) = withComponents(Helpers.mergeVararg(component, *components))

    override fun withUniqueId(id: Int): OverflowMenuGroupComponent
}

suspend fun <T> ComponentScope<OverflowMenu>.overflowMenu(content: suspend MessageComponentScope<OverflowMenuGroupComponent>.() -> T): T {
    val (children, result) = collectMessage(content)

    appendLayout(children.nodes) {
        OverflowMenu.of(it)
    }

    return result
}

suspend fun <T> ComponentScope<OverflowMenuGroupComponent>.group(
    label: String? = null,
    content: suspend MessageComponentScope<OverflowMenuGroupChildComponent>.() -> T,
): T {
    val (children, result) = collectMessage(content)

    appendLayout(children.nodes) {
        OverflowMenuGroupComponentImpl(label, it)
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

private data class OverflowMenuGroupComponentImpl(
    private val label: String?,
    private val children: Collection<OverflowMenuGroupChildComponent>,
) : OverflowMenuGroupComponent {
    override fun getType() = Component.Type.UNKNOWN

    override fun withLabel(label: String?) = copy(label = label)
    override fun withComponents(components: Collection<OverflowMenuGroupChildComponent>) = copy(children = components)

    override fun getLabel() = label
    override fun getComponents(): List<OverflowMenuGroupChildComponentUnion> =
        ComponentsUtil.membersToUnion(children, OverflowMenuGroupChildComponentUnion::class.java)

    override fun getUniqueId() = -1
    override fun withUniqueId(id: Int) = throw UnsupportedOperationException()
}
