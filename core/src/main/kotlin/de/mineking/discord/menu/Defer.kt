package de.mineking.discord.menu

sealed interface Defer {
    data object None : Defer
    data object Edit : Defer
    data class Reply(val ephemeral: Boolean) : Defer
}
