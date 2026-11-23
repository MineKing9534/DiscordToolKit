package de.mineking.discord.menu.components

import de.mineking.discord.menu.MenuScope
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.replacer.IReplaceable
import net.dv8tion.jda.api.components.tree.ComponentTree

/** Changes one component's attributes, preserving its type, custom ID and children. */
typealias ComponentTransformer = (Component) -> Component

/** Selects how a local transformation combines with the inherited transformation. */
enum class ComponentTransformationMode {
    /** Ignore the inherited transformation. */
    Replace,

    /** Run the parent first, allowing the local transformation to override its result. */
    ParentFirst,

    /** Run the local transformation first, allowing the parent to override its result. */
    LocalFirst,
}

/** Captures an explicitly ordered transformation chain for each component declared in this scope. */
suspend fun <S : MenuScope> S.withComponentTransformer(
    transform: ComponentTransformer,
    mode: ComponentTransformationMode,
    content: suspend S.() -> Unit,
) {
    val parent = componentContext[ComponentContextKeys.Transformer]
    val combined = when (mode) {
        ComponentTransformationMode.Replace -> transform
        ComponentTransformationMode.ParentFirst -> { component -> transform(parent(component)) }
        ComponentTransformationMode.LocalFirst -> { component -> parent(transform(component)) }
    }
    provideContext(ComponentContextKeys.Transformer provides combined, content = content)
}

/** Raw component trees have no separately registered child nodes, so visit their descendants here. */
internal fun transformComponentTree(component: Component, transform: ComponentTransformer): Component {
    val updated = if (component is IReplaceable) {
        component.replace { child -> transformComponentTree(child, transform) }
    } else {
        component
    }
    return transformComponent(updated, transform)
}

internal fun transformComponent(component: Component, transform: ComponentTransformer): Component {
    val result = transform(component)
    if (result === component) return component
    require(result.type == component.type) { "Component transformations must preserve the component type" }
    require((result as? ICustomId)?.customId == (component as? ICustomId)?.customId) {
        "Component transformations must preserve custom IDs"
    }
    val before = ComponentTree.of(listOf(component)).findAll(Component::class.java).filterNot { it === component }
    val after = ComponentTree.of(listOf(result)).findAll(Component::class.java).filterNot { it === result }
    require(before.size == after.size && before.indices.all { before[it] === after[it] }) {
        "Component transformations must preserve children; each child receives its own scoped transformation"
    }
    return result
}
