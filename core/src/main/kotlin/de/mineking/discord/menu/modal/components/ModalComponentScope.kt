package de.mineking.discord.menu.modal.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.components.ComponentBuilder
import de.mineking.discord.menu.components.SelectComponentScope
import de.mineking.discord.menu.components.collectContent
import de.mineking.discord.menu.execution
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

/** Preserves modal-menu kind as well as the native JDA nesting restrictions. */
@MenuDsl
interface ModalComponentScope<in C : Component> : SelectComponentScope<C, ModalInteractionEvent, ModalInteractionEvent>

@OptIn(InternalDiscordToolKitApi::class)
internal suspend fun <C : Component, R> DeclarationScope.collectModalResult(
    content: suspend ModalComponentScope<C>.() -> R,
): Pair<ComponentBuilder<C>, R> {
    val scope = execution()
    val children = object :
        ComponentBuilder<C>(
            scope.transaction,
            context,
            phase,
            scope.path,
            scope.pass,
            scope.componentContext,
        ),
        ModalComponentScope<C> { }
    return children to children.collectContent { content(children) }
}
