package de.mineking.discord.menu.components

import de.mineking.discord.menu.internal.ComponentRoute
import de.mineking.discord.menu.internal.validateActionBindings
import de.mineking.discord.menu.internal.validateComponentRoutes
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.tree.ComponentTree

internal data class ComponentMetadata(
    val routes: List<ComponentRoute>,
    val arguments: Map<Int, ByteArray>,
)

/** Assign routes in the same child-first order used by ComponentNode.render before encoding the payload. */
internal fun prepareComponents(roots: List<ComponentNode<*>>, modal: Boolean = false): ComponentMetadata {
    val routes = mutableListOf<ComponentRoute>()
    val arguments = mutableMapOf<Int, ByteArray>()
    fun visit(node: ComponentNode<*>) {
        node.children.forEach(::visit)
        node.createRoute(routes.size + 1, modal)?.let { route ->
            routes += route
            node.action?.binding?.let { arguments[route.index] = it }
        }
    }
    roots.forEach(::visit)
    validateComponentRoutes(routes, modal)
    validateActionBindings(arguments, routes.filter { it.actionHash != 0 }.map { it.index }.toSet())
    return ComponentMetadata(routes, arguments)
}

internal fun validateComponentIds(components: List<Component>) {
    val numericIds = mutableSetOf<Int>()
    ComponentTree.of(components).findAll(Component::class.java).forEach { component ->
        require(component.uniqueId <= 0 || numericIds.add(component.uniqueId)) {
            "Duplicate component numeric ID: ${component.uniqueId}"
        }
    }
}
