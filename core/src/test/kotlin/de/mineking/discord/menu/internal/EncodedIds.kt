package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.components.IdGenerator

internal data class EncodedModalIds(val modalId: String, val fieldIds: List<ComponentId>)

internal fun MenuCodec.encodeMessageIds(snapshot: MenuSnapshot, routes: List<ComponentRoute>): List<ComponentId> {
    validateTransport(snapshot, routes, modal = false)
    val generator = IdGenerator(encode(snapshot), ComponentIdPrefix)
    val ids = routes.sortedBy { it.index }.map { ComponentId(it.uniqueId, generator.next()) }
    generator.finish()
    return ids
}

internal fun MenuCodec.encodeModalIds(
    snapshot: MenuSnapshot,
    defer: Defer,
    routes: List<ComponentRoute> = emptyList(),
): EncodedModalIds {
    validateTransport(snapshot, routes, modal = true)
    val generator = IdGenerator(encodeModal(snapshot, defer), ModalIdPrefix)
    val header = generator.next()
    val fields = routes.sortedBy { it.index }.map { ComponentId(it.uniqueId, generator.next()) }
    generator.finish()
    return EncodedModalIds(header, fields)
}

private fun validateTransport(snapshot: MenuSnapshot, routes: List<ComponentRoute>, modal: Boolean) {
    validateComponentRoutes(routes, modal)
    validateActionBindings(snapshot.arguments, routes.filter { it.actionHash != 0 }.map { it.index }.toSet())
}
