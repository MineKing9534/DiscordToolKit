package de.mineking.discord

import kotlinx.coroutines.future.await
import kotlinx.serialization.Serializable
import net.dv8tion.jda.api.requests.RestAction

suspend fun <T> RestAction<T>.await(): T = submit().await()

@JvmInline
@Serializable
value class DiscordColor(val rgb: Int)
