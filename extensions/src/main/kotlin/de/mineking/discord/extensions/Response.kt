package de.mineking.discord.extensions

import de.mineking.discord.interaction.InteractionReplyScope
import de.mineking.discord.menu.message.MessageRenderScope
import de.mineking.discord.menu.runtime.MenuContext

/** Builds a Components V2 reply with runtime-owned actions and memory. */
context(context: DiscordToolKitContext<*>)
suspend fun InteractionReplyScope<*>.reply(
    ephemeral: Boolean? = null,
    builder: suspend MessageRenderScope<Unit>.() -> Unit,
) {
    val rendered = context.menuRuntime.renderGlobalReply(MenuContext(interaction, jda), builder)
    reply(rendered.toCreateData(), ephemeral)
}
