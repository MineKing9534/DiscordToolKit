package de.mineking.discord.menu.message.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.components.ComponentBuilder
import de.mineking.discord.menu.components.SelectComponentScope
import de.mineking.discord.menu.components.collectContent
import de.mineking.discord.menu.execution
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent

/** Preserves message-menu kind as well as the native JDA nesting restrictions. */
@MenuDsl
interface MessageComponentScope<in C : Component> : SelectComponentScope<C, StringSelectInteractionEvent, EntitySelectInteractionEvent>

@OptIn(InternalDiscordToolKitApi::class)
internal suspend fun <C : Component, R> DeclarationScope.collectMessage(
    content: suspend MessageComponentScope<C>.() -> R,
): Pair<ComponentBuilder<C>, R> {
    val scope = execution()
    val children = object : MessageComponentScope<C>, ComponentBuilder<C>(
        scope.transaction,
        context,
        phase,
        scope.path,
        scope.pass,
        scope.componentContext,
    ) {}

    val result = children.collectContent { content(children) }
    return children to result
}
