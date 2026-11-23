package de.mineking.discord.menu.message

import de.mineking.discord.menu.MenuRenderScope
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.state.StateTransaction
import net.dv8tion.jda.api.components.MessageTopLevelComponent
import net.dv8tion.jda.api.utils.messages.MessageEditBuilder

class MessageRenderScope<I> internal constructor(
    transaction: StateTransaction,
    context: MenuContext,
    phase: MenuPhase,
    internal override val pass: MessageRenderPass = MessageRenderPass(),
) : MenuRenderScope<I, MessageTopLevelComponent>(transaction, context, phase, pass),
    MessageComponentScope<MessageTopLevelComponent> {
    /** The runtime owns component IDs, components and the V2 flag; other message settings are preserved. */
    var messageBuilder: MessageEditBuilder = MessageEditBuilder().setAllowedMentions(emptyList()).useComponentsV2(true)
}
