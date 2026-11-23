package de.mineking.discord.menu.runtime

import de.mineking.discord.menu.ActionDefinition
import de.mineking.discord.menu.ActionScope
import de.mineking.discord.menu.internal.ActionOwner
import de.mineking.discord.menu.internal.MenuSnapshot
import de.mineking.discord.menu.modal.ModalRenderScope
import kotlinx.coroutines.currentCoroutineContext
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

internal class ModalInputInvocation(
    val action: ActionDefinition,
    val captures: ByteArray?,
    val callback: suspend ActionScope<*>.() -> Unit,
)

/** Decode every field before running any callback, including when fields are not read by handlers. */
internal suspend fun prepareModalInputs(
    scope: ModalRenderScope<*>,
    context: MenuContext,
    snapshot: MenuSnapshot,
    count: Int,
): List<ModalInputInvocation> {
    if (count == 0) {
        val fields = (context.interaction as? ModalInteractionEvent)?.values.orEmpty()
        if (fields.isNotEmpty()) invalidModalInput("Unexpected modal input")
        return emptyList()
    }
    val event = context.interaction as? ModalInteractionEvent ?: invalidModalInput("Modal inputs require a ModalInteractionEvent")
    val fields = event.values
    val inputs = fields.map { scope.transaction.runtime.codec.route(it.uniqueId) to it }
    if (inputs.size != count || inputs.map { it.first.index }.toSet() != (1..count).toSet()) {
        invalidModalInput("Missing or duplicate modal input")
    }
    return inputs.sortedBy { it.first.index }.mapNotNull { (binding, mapping) ->
        val captures = snapshot.arguments[binding.index]
        if (binding.actionHash == 0) {
            if (captures != null) invalidModalInput("An inert modal input cannot have captures")
            return@mapNotNull null
        }
        val action = if (binding.global) {
            scope.transaction.runtime.globalActions.find(binding.actionHash)
        } else {
            scope.pass.actions[binding.actionHash]?.takeIf { it.owner is ActionOwner.Local }
        } ?: throw UnavailableAction("This modal input action is no longer available")
        if (action.hash != binding.actionHash || (action.owner is ActionOwner.Global) != binding.global) {
            invalidModalInput("Modal action route does not match its owner")
        }
        ActionOwner.Local(scope).accepts(action.owner)
        prepareModalInvocation(scope, context, action, captures) { action.prepareModal(captures, mapping) }
    }
}

private suspend fun prepareModalInvocation(
    scope: ModalRenderScope<*>,
    context: MenuContext,
    action: ActionDefinition,
    captures: ByteArray?,
    prepare: () -> (suspend ActionScope<*>.() -> Unit),
): ModalInputInvocation {
    val environment = ActionScope(
        scope.transaction,
        context,
        action.environment,
        scope.submissionDefer,
        action.eventType,
        globalAction = action.owner is ActionOwner.Global,
        coroutineContext = currentCoroutineContext(),
    )
    return duringMenuExecution(checkNotNull(scope.pass.menu), MenuErrorStage.ModalSubmit, action.key, environment) {
        if (action.parameterized != (captures != null)) throw InvalidMenuState("Invalid modal captures for '${action.key}'")
        if (context.interaction != null && !action.eventType.isInstance(context.interaction)) {
            throw InvalidMenuState("Modal action '${action.key}' expects ${action.eventType.simpleName}")
        }
        ModalInputInvocation(action, captures, prepare())
    }
}

private fun invalidModalInput(message: String): Nothing = throw InvalidMenuState(message)
