package de.mineking.discord.menu.modal

import de.mineking.discord.menu.components.IdGenerator
import de.mineking.discord.menu.components.prepareComponents
import de.mineking.discord.menu.components.validateComponentIds
import de.mineking.discord.menu.internal.MenuCodec
import de.mineking.discord.menu.internal.MenuSnapshot
import de.mineking.discord.menu.internal.ModalIdPrefix
import net.dv8tion.jda.api.modals.Modal

internal fun encodeModal(scope: ModalRenderScope<*>, snapshot: MenuSnapshot, codec: MenuCodec): Modal {
    val metadata = prepareComponents(scope.nodes, modal = true)
    val payload = codec.encodeModal(snapshot.copy(arguments = metadata.arguments), scope.submissionDefer)
    val ids = IdGenerator(payload, ModalIdPrefix)
    val modalId = ids.next()
    val routes = metadata.routes.iterator()
    val components = scope.nodes.map { it.render(ids, routes) }
    ids.finish()
    validateComponentIds(components)
    return Modal.create(modalId, scope.title).addComponents(components).build()
}
