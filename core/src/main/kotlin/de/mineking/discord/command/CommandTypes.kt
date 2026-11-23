package de.mineking.discord.command

import net.dv8tion.jda.api.interactions.commands.Command

@DslMarker
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
annotation class CommandDsl

sealed interface CommandTarget {
    data object Global : CommandTarget
    data class Guild(val id: Long) : CommandTarget {
        init {
            require(id > 0) { "Guild ID must be positive" }
        }
    }
}

sealed interface ReplyMode {
    data object Manual : ReplyMode
    data class Defer(val ephemeral: Boolean = false) : ReplyMode
}

/** A canonical native route. Underscores are identifiers, never ancestry separators. */
data class CommandRoute(val type: Command.Type, val root: String, val group: String? = null, val subcommand: String? = null)
