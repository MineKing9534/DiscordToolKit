package de.mineking.discord.menu.message

import de.mineking.discord.menu.Menu
import de.mineking.discord.menu.internal.LookupTarget
import de.mineking.discord.menu.internal.RenderPass

/** Only message bodies can declare children; their registry follows the reconstructed message ancestry. */
internal class MessageRenderPass(
    lookup: LookupTarget? = null,
    override val menu: MessageMenu<*>? = null,
    inherited: MessageRenderPass? = null,
    val globalActionsOnly: Boolean = false,
    reconstructingParent: Boolean = false,
) : RenderPass(lookup, inherited, reconstructingParent) {
    val nestedMenus: MutableMap<String, Menu<*>> = inherited?.nestedMenus ?: linkedMapOf()
}
