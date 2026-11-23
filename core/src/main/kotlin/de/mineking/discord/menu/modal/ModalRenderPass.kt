package de.mineking.discord.menu.modal

import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.internal.LookupTarget
import de.mineking.discord.menu.internal.RenderPass
import de.mineking.discord.menu.message.MessageRenderPass

/** Modal fields belong to this leaf body, never to a reconstructed parent or an earlier pass. */
internal class ModalRenderPass(
    lookup: LookupTarget? = null,
    override val menu: ModalMenu<*>? = null,
    inherited: MessageRenderPass? = null,
) : RenderPass(lookup, inherited) {
    var valueIndex = 0
    val inputActions = mutableListOf<ComponentAction>()
}
