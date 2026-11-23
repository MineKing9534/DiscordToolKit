package de.mineking.discord.menu.internal

import de.mineking.discord.menu.ActionDefinition
import de.mineking.discord.menu.Menu

/** Declaration data shared by message and modal reconstruction. Presentation state is local to each pass. */
internal abstract class RenderPass(
    val lookup: LookupTarget? = null,
    inherited: RenderPass? = null,
    val reconstructingParent: Boolean = false,
) {
    abstract val menu: Menu<*>?
    val declarations: MutableMap<Int, String> = inherited?.declarations ?: mutableMapOf()
    val actions: MutableMap<Int, ActionDefinition> = inherited?.actions ?: linkedMapOf()
    val actionKeys: MutableSet<String> = inherited?.actionKeys ?: mutableSetOf()
    var presentationDepth = 0
}
