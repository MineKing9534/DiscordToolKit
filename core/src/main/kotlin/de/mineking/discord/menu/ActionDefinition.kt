package de.mineking.discord.menu

import de.mineking.discord.menu.components.ComponentContext
import de.mineking.discord.menu.internal.ActionOwner
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.interactions.modals.ModalMapping

internal class ActionEnvironment(val menuId: String, val path: List<String>, val componentContext: ComponentContext)

internal class ActionDefinition(
    val key: String,
    val hash: Int,
    val defer: Defer,
    val owner: ActionOwner,
    val captureCount: Int,
    val eventType: Class<out GenericInteractionCreateEvent>,
    val callback: suspend ActionScope<*>.(ByteArray?) -> Unit,
    val environment: ActionEnvironment,
) {
    lateinit var prepareModal: (ByteArray?, ModalMapping) -> (suspend ActionScope<*>.() -> Unit)
    val parameterized: Boolean get() = captureCount != 0
}
