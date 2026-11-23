package de.mineking.discord.command.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.UserContextInteractionEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter

/** Runs interactions and enabled startup synchronization in the caller-owned scope. Cancel it when the bot shuts down. */
class CommandListener(private val manager: CommandManager, private val scope: CoroutineScope) : ListenerAdapter() {
    init {
        manager.startAutoSync(scope)
    }

    override fun onSlashCommandInteraction(event: SlashCommandInteractionEvent) {
        dispatch { manager.handle(event) }
    }

    override fun onUserContextInteraction(event: UserContextInteractionEvent) {
        dispatch { manager.handle(event) }
    }

    override fun onMessageContextInteraction(event: MessageContextInteractionEvent) {
        dispatch { manager.handle(event) }
    }

    override fun onCommandAutoCompleteInteraction(event: CommandAutoCompleteInteractionEvent) {
        dispatch { manager.handle(event) }
    }

    private fun dispatch(handler: suspend () -> DispatchResult) {
        scope.launch { handler() }
    }
}
