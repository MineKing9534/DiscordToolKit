package de.mineking.discord.extensions.components

import de.mineking.discord.menu.PendingRenderPolicy
import de.mineking.discord.menu.runtime.MenuContext
import net.dv8tion.jda.api.components.ActionComponent
import net.dv8tion.jda.api.components.replacer.ComponentReplacer
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.utils.messages.MessageEditBuilder
import net.dv8tion.jda.api.utils.messages.MessageEditData

/** Default pending-render policy: disable every action component without changing labels or content. */
object DisableComponentsPendingRender : PendingRenderPolicy {
    override suspend fun createPendingMessage(context: MenuContext, source: Message): MessageEditData {
        val disabled = MessageComponentTree.of(source.components)
            .replace(
                ComponentReplacer.of(
                    ActionComponent::class.java,
                    { true },
                    { component -> component.withDisabled(true) },
                ),
            )

        return MessageEditBuilder()
            .setComponents(disabled.components)
            .useComponentsV2(source.isUsingComponentsV2)
            .build()
    }
}
