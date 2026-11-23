package de.mineking.discord.menu.modal

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentNode
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.append
import de.mineking.discord.menu.execution
import de.mineking.discord.menu.internal.ActionOwner
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.internal.ComponentRoute
import de.mineking.discord.menu.internal.MaxComponentCount
import de.mineking.discord.menu.runtime.MenuPhase
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.selections.EntitySelectMenu
import net.dv8tion.jda.api.components.tree.ComponentTree

/** Presentation-only binding; declarations and callback code belong outside renderOnly. */
@OptIn(InternalDiscordToolKitApi::class)
internal fun <C : Component> ComponentScope<C>.modalActionComponent(
    action: ComponentAction,
    build: (String) -> C,
) {
    val scope = execution()
    action.definition?.owner?.let { ActionOwner.Local(scope).accepts(it) }
    val pass = checkNotNull(scope.pass as? ModalRenderPass) { "Modal inputs require a modal scope" }
    if (phase != MenuPhase.Render) return
    require(pass.inputActions.size < MaxComponentCount) { "Too many modal fields" }
    pass.inputActions += action
    val route = ComponentRoute(action.hash, Defer.None, pass.inputActions.size, action.isGlobal)
    append(
        ComponentNode(1, emptyList(), build = { ids ->
            val id = ids.next()
            val component = build(id)
            require(component is ICustomId && component.customId == id) { "Modal fields must use the supplied custom ID" }
            require(ComponentTree.of(listOf(component)).findAll(Component::class.java).size == 1) {
                "Modal field factories must return a single input component"
            }
            // JDA's EntitySelectMenu.createCopy() omits the modal required flag.
            val numbered = if (component is EntitySelectMenu) {
                component.createCopy().setRequired(component.isRequired).setUniqueId(route.uniqueId).build()
            } else {
                component.withUniqueId(route.uniqueId)
            }
            @Suppress("UNCHECKED_CAST")
            (numbered as C)
        }),
    )
}
