package de.mineking.discord.menu.message

import de.mineking.discord.menu.components.IdGenerator
import de.mineking.discord.menu.components.prepareComponents
import de.mineking.discord.menu.components.validateComponentIds
import de.mineking.discord.menu.internal.ComponentIdPrefix
import de.mineking.discord.menu.internal.MenuCodec
import de.mineking.discord.menu.internal.MenuSnapshot

internal fun encodeMessage(scope: MessageRenderScope<*>, snapshot: MenuSnapshot, codec: MenuCodec): RenderedMessage {
    val metadata = prepareComponents(scope.nodes)
    val globalOnly = metadata.routes.all { it.global || it.actionHash == 0 }
    require(!scope.pass.globalActionsOnly || globalOnly) { "Reply helpers only support runtime-owned global actions" }
    val envelope = if (globalOnly) {
        MenuSnapshot("", emptyMap(), metadata.arguments)
    } else {
        snapshot.copy(arguments = metadata.arguments)
    }
    val payload = if (metadata.routes.isEmpty()) "" else codec.encode(envelope)
    val ids = IdGenerator(payload, ComponentIdPrefix)
    val routes = metadata.routes.iterator()
    val components = scope.nodes.map { it.render(ids, routes) }
    ids.finish()
    validateComponentIds(components)
    require(scope.messageBuilder.content.isEmpty() && scope.messageBuilder.embeds.isEmpty()) {
        "Components V2 menus do not support message content or embeds; use text(...)"
    }
    val result = RenderedMessage(scope.messageBuilder.useComponentsV2(true).setComponents(components).build())
    result.toCreateData()
    return result
}
