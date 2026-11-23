package de.mineking.discord.command.runtime

import de.mineking.discord.command.CommandTarget
import net.dv8tion.jda.api.interactions.commands.Command

sealed interface SyncMode {
    /** Synchronizes the entire set: upserts unless undeclared remote commands require destructive replacement. */
    data object Auto : SyncMode

    /** Updates declared commands and retains all undeclared remote commands, including old names after a rename. */
    data object Upsert : SyncMode

    /** Destructive: replaces the entire target command set, deleting every undeclared remote command. */
    data object ReplaceAll : SyncMode
}

data class SyncedCommand(val type: Command.Type, val name: String)

data class SyncReport(
    val target: CommandTarget,
    val created: List<SyncedCommand>,
    val updated: List<SyncedCommand>,
    val unchanged: List<SyncedCommand>,
    val deleted: List<SyncedCommand>,
    val retained: List<SyncedCommand>,
)
