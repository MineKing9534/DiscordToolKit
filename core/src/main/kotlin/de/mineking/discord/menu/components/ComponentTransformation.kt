package de.mineking.discord.menu.components

import de.mineking.discord.menu.MenuScope
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.tree.ComponentTree

/**
 * Changes presentation attributes, preserving type, numeric ID, custom ID and children.
 * Children are transformed before their parent, so parents receive already-transformed children.
 * Raw JDA subtrees use replacement traversal; JDA 6.5 does not descend into raw Label children.
 */
typealias ComponentTransformer = (Component) -> Component

/** Combines inherited and local transformers on each component; traversal remains child-first. */
enum class ComponentTransformationMode {
    /** Ignore the inherited transformation. */
    Replace,

    /** Run the inherited transformer first, allowing the local transformer to override its result. */
    ParentFirst,

    /** Run the local transformer first, allowing the inherited transformer to override its result. */
    LocalFirst,
}

/** Captures the transformation chain applied to each component declared in this scope. */
suspend fun <S : MenuScope, T> S.withComponentTransformer(
    transform: ComponentTransformer,
    mode: ComponentTransformationMode,
    content: suspend S.() -> T,
): T {
    val parent = componentContext[ComponentContextKeys.Transformer]
    val combined = when (mode) {
        ComponentTransformationMode.Replace -> transform
        ComponentTransformationMode.ParentFirst -> { component -> transformComponent(transformComponent(component, parent), transform) }
        ComponentTransformationMode.LocalFirst -> { component -> transformComponent(transformComponent(component, transform), parent) }
    }
    return provideContext(ComponentContextKeys.Transformer provides combined, content = content)
}

internal fun transformComponent(component: Component, transform: ComponentTransformer): Component {
    val type = component.type
    val uniqueId = component.uniqueId
    val customId = (component as? ICustomId)?.customId
    val before = ComponentTree.of(listOf(component)).findAll(Component::class.java).filterNot { it === component }
    val result = transform(component)
    require(result.type == type) { "Component transformations must preserve the component type" }
    require(result.uniqueId == uniqueId) { "Component transformations must preserve numeric IDs" }
    require((result as? ICustomId)?.customId == customId) { "Component transformations must preserve custom IDs" }
    val after = ComponentTree.of(listOf(result)).findAll(Component::class.java).filterNot { it === result }
    require(before.size == after.size && before.indices.all { before[it] === after[it] }) {
        "Component transformations must preserve children"
    }
    return result
}
