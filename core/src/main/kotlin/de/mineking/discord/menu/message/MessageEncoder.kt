package de.mineking.discord.menu.message

import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.components.IndexedAction
import de.mineking.discord.menu.components.indexedActions
import de.mineking.discord.menu.internal.ComponentRoute
import de.mineking.discord.menu.internal.MaxComponentCount
import de.mineking.discord.menu.internal.MenuCodec
import de.mineking.discord.menu.internal.MenuSnapshot
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.MessageTopLevelComponent
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.replacer.IReplaceable
import net.dv8tion.jda.api.components.tree.ComponentTree

internal fun encodeMessage(scope: MessageRenderScope<*>, snapshot: MenuSnapshot, codec: MenuCodec): RenderedMessage {
    val componentCount = scope.nodes.sumOf { it.componentCount }
    require(componentCount <= MaxComponentCount) {
        "Messages support at most $MaxComponentCount components, including layout components"
    }
    val actions = indexedActions(scope.nodes)
    if (scope.pass.globalActionsOnly) {
        require(actions.all { it.reference.isGlobal || it.reference.hash == 0 }) { "Reply helpers only support runtime-owned global actions" }
    }
    val byIndex = encodeActionIds(actions, snapshot, codec)
    val byCustomId = byIndex.entries.associateBy { it.value.customId }
    val ids = actions.map { byIndex.getValue(it.index).customId }.iterator()
    val built = scope.nodes.map { it.build(ids) }
    if (scope.pass.globalActionsOnly) {
        val components = ComponentTree.of(built).findAll(ICustomId::class.java)
        require(components.all { it.customId == null || it.customId in byCustomId }) {
            "Reply helpers only support runtime-owned global actions"
        }
    }
    var index = 0
    val components = built.map { root ->
        number(root) { component ->
            val position = ++index
            val entry = (component as? ICustomId)?.customId?.let { byCustomId[it] }
            val declaredPosition = entry?.key
            require(declaredPosition == null || declaredPosition == position) {
                "A component factory changed its declared layout structure"
            }
            component.withUniqueId(entry?.value?.uniqueId ?: position)
        } as MessageTopLevelComponent
    }
    check(index == componentCount) { "The rendered component tree does not match its declared structure" }
    require(scope.messageBuilder.content.isEmpty() && scope.messageBuilder.embeds.isEmpty()) {
        "Components V2 menus do not support message content or embeds; use text(...)"
    }
    val result = RenderedMessage(scope.messageBuilder.useComponentsV2(true).setComponents(components).build())
    result.toCreateData()
    return result
}

/** Keep layout positions alongside IDs instead of decoding our own output during rendering. */
private fun encodeActionIds(
    actions: List<IndexedAction>,
    snapshot: MenuSnapshot,
    codec: MenuCodec,
): Map<Int, ComponentId> {
    if (actions.isEmpty()) return emptyMap()
    val routes = actions.map { ComponentRoute(it.reference.hash, it.reference.defer, it.index, it.reference.isGlobal) }
    val arguments = actions.mapNotNull { action -> action.reference.binding?.let { action.index to it } }.toMap()
    val envelope = if (routes.none { !it.global && it.actionHash != 0 }) {
        MenuSnapshot("", emptyMap(), arguments)
    } else {
        snapshot.copy(arguments = arguments)
    }
    return codec.encode(envelope, routes).associateBy { codec.route(it.uniqueId).index }
}

/** Copy children before their parent, preserving JDA's supported nesting and component attributes. */
private fun number(component: Component, transform: (Component) -> Component): Component {
    val updated = if (component is IReplaceable) {
        component.replace { child -> number(child, transform) }
    } else {
        component
    }
    return transform(updated)
}
