package de.mineking.discord

@RequiresOptIn
annotation class InternalDiscordToolKitApi

@RequiresOptIn(level = RequiresOptIn.Level.WARNING)
annotation class DangerousDiscordToolKitApi(val message: String)
