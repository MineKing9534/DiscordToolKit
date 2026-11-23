package de.mineking.discord.menu.message

import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.components.menuComponentIds
import net.dv8tion.jda.api.components.MessageTopLevelComponent
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder
import net.dv8tion.jda.api.utils.messages.MessageCreateData
import net.dv8tion.jda.api.utils.messages.MessageEditData

/** A durable Components V2 render, with no live callbacks or state store attached. */
class RenderedMessage internal constructor(private val data: MessageEditData) {
    val components: List<MessageTopLevelComponent> get() = data.components
    val componentIds: List<ComponentId> get() = MessageComponentTree.of(components).menuComponentIds()
    val customIds: List<String> get() = componentIds.map { it.customId }

    fun toCreateData(): MessageCreateData = MessageCreateBuilder.fromEditData(data).build()
    fun toEditData(): MessageEditData = data
}
