package de.mineking.discord.menu.components

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.internal.ComponentRoute
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.collapsible.CollapsibleItem
import net.dv8tion.jda.api.components.collapsible.CollapsibleItemChildComponent
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroup
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroupChildComponent
import net.dv8tion.jda.api.components.replacer.IReplaceable
import net.dv8tion.jda.api.components.tree.ComponentTree

/** Projects JDA declaration values onto their actual component trees; items and groups have no component root. */
internal fun componentTree(value: Any?): List<Component> {
    val roots = when (value) {
        is Component -> listOf(value)
        is CollapsibleItem -> value.components
        is OverflowMenuGroup -> value.components
        else -> error("Unsupported component declaration value")
    }
    return ComponentTree.of(roots).findAll(Component::class.java)
}

/** A declaration owns its children, binding and scoped transformation until materialization. */
class ComponentNode<out C> internal constructor(
    internal val children: List<ComponentNode<*>>,
    internal val action: ComponentAction?,
    private val transform: ComponentTransformer,
    private val native: C? = null,
    private val factory: (List<Any?>, ComponentId?) -> C,
) {
    internal fun createRoute(index: Int, modal: Boolean): ComponentRoute? {
        val binding = action ?: return null
        return ComponentRoute(binding.hash, if (modal) Defer.None else binding.defer, index, binding.isGlobal)
    }

    internal fun render(ids: IdGenerator, routes: Iterator<ComponentRoute>): C {
        val renderedChildren = children.map { it.render(ids, routes) }
        val id = action?.let { ComponentId(routes.next().uniqueId, ids.next()) }
        val component = factory(renderedChildren, id)
        if (id != null) {
            require(component is Component && component.uniqueId == id.uniqueId) {
                "A component factory must use the supplied numeric ID"
            }
            require(component is ICustomId && component.customId == id.customId) {
                "A custom component factory must use the supplied custom ID"
            }
        }
        if (native == null) {
            val expected = renderedChildren.flatMap(::componentTree)
            val actual = componentTree(component).filterNot { it === component }
            require(actual.size == expected.size && actual.indices.all { actual[it] === expected[it] }) {
                "Component factories must preserve their registered children; action-bound factories must return a single component"
            }
        }
        @Suppress("UNCHECKED_CAST")
        return when {
            native != null -> transformNative(component)
            component is Component -> transformComponent(component, transform)
            else -> component
        } as C
    }

    private fun transformNative(value: Any?): Any = when (value) {
        is CollapsibleItem -> value.withComponents(
            value.components.map {
                transformNative(it) as CollapsibleItemChildComponent
            },
        )
        is OverflowMenuGroup -> value.withComponents(
            value.components.map {
                transformNative(it) as OverflowMenuGroupChildComponent
            },
        )
        is Component -> transformNativeComponent(value)
        else -> error("Unsupported component declaration value")
    }

    private fun transformNativeComponent(component: Component): Component {
        val rebuilt = if (component is IReplaceable) component.replace(::transformNativeComponent) else component
        val result = transformComponent(rebuilt, transform)
        // Returning the original layout would make JDA visit its children again.
        return if (result === component && result is IReplaceable) result.replace { it } else result
    }

    companion object {
        internal fun <C> raw(
            component: C,
            transform: ComponentTransformer,
        ): ComponentNode<C> = ComponentNode(emptyList(), null, transform, component) { _, _ -> component }
    }
}
