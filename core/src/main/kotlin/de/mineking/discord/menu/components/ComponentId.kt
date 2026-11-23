package de.mineking.discord.menu.components

import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.tree.ComponentTree

/** Both Discord identifiers are needed: routing lives in [uniqueId], snapshot bytes in [customId]. */
data class ComponentId(val uniqueId: Int, val customId: String)

internal fun ComponentTree<*>.menuComponentIds(): List<ComponentId> = findAll(ICustomId::class.java)
    .mapNotNull { component ->
        component.customId?.let { ComponentId(component.uniqueId, it) }
    }
