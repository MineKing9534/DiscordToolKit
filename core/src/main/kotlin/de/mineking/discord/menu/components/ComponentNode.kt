package de.mineking.discord.menu.components

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.internal.ComponentRoute
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.replacer.IReplaceable
import net.dv8tion.jda.api.components.tree.ComponentTree

/** A declaration owns its children, binding and scoped transformation until materialization. */
class ComponentNode<out C : Component> internal constructor(
    internal val children: List<ComponentNode<*>>,
    internal val action: ComponentAction?,
    private val transform: ComponentTransformer,
    private val native: C? = null,
    private val factory: (List<Component>, ComponentId?) -> C,
) {
    internal fun createRoute(index: Int, modal: Boolean): ComponentRoute? {
        val binding = action ?: return null
        return ComponentRoute(binding.hash, if (modal) Defer.None else binding.defer, index, binding.isGlobal)
    }

    internal fun render(ids: IdGenerator, routes: Iterator<ComponentRoute>): C {
        val renderedChildren = children.map { it.render(ids, routes) }
        val id = action?.let { ComponentId(routes.next().uniqueId, ids.next()) }
        val component = factory(renderedChildren, id)
        require(id == null || component.uniqueId == id.uniqueId) {
            "A component factory must use the supplied numeric ID"
        }
        if (id != null) {
            require(component is ICustomId && component.customId == id.customId) {
                "A custom component factory must use the supplied custom ID"
            }
        }
        if (native == null) {
            val expected = ComponentTree.of(renderedChildren).findAll(Component::class.java)
            val actual = ComponentTree.of(listOf(component)).findAll(Component::class.java).filterNot { it === component }
            require(actual.size == expected.size && actual.indices.all { actual[it] === expected[it] }) {
                "Component factories must preserve their registered children; action-bound factories must return a single component"
            }
        }
        @Suppress("UNCHECKED_CAST")
        return (if (native == null) transformComponent(component, transform) else transformNative(component)) as C
    }

    private fun transformNative(component: Component): Component {
        val rebuilt = if (component is IReplaceable) component.replace(::transformNative) else component
        val result = transformComponent(rebuilt, transform)
        // Returning the original layout would make JDA visit its children again.
        return if (result === component && result is IReplaceable) result.replace { it } else result
    }

    companion object {
        internal fun <C : Component> raw(
            component: C,
            transform: ComponentTransformer,
        ): ComponentNode<C> = ComponentNode(emptyList(), null, transform, component) { _, _ -> component }
    }
}
