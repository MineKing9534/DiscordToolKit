package de.mineking.discord.menu.modal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.internal.ComponentRoute
import de.mineking.discord.menu.internal.MenuCodec
import de.mineking.discord.menu.internal.MenuSnapshot
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.modals.Modal

internal fun encodeModal(scope: ModalRenderScope<*>, snapshot: MenuSnapshot, codec: MenuCodec): Modal {
    val actions = scope.pass.inputActions
    val routes = actions.mapIndexed { index, action -> ComponentRoute(action.hash, Defer.None, index + 1, action.isGlobal) }
    val arguments = actions.mapIndexedNotNull { index, action -> action.binding?.let { index + 1 to it } }.toMap()
    val encoded = codec.encodeModalWithInputs(snapshot.copy(arguments = arguments), scope.submissionDefer, routes)
    val ids = encoded.fieldIds.map { it.customId }.iterator()
    val components = scope.nodes.map { it.build(ids) }
    check(!ids.hasNext()) { "Unused modal input IDs" }
    return Modal.create(encoded.modalId, scope.title).addComponents(components).build().also { modal ->
        val fields = modal.componentTree.findAll(ICustomId::class.java).mapNotNull { field ->
            field.customId?.let { ComponentId((field as net.dv8tion.jda.api.components.Component).uniqueId, it) }
        }
        require(fields == encoded.fieldIds) { "Modal component factories must preserve field IDs and numeric routes; raw inputs must be action-bound" }
    }
}
