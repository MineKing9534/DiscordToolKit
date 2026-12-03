package de.mineking.discord.menu.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.runtime.ActionExecution
import net.dv8tion.jda.api.components.Component

/**
 * Runs [content] now, returning its result and a function that inserts its captured components later.
 * The insertion function accepts a compatible component scope in the same declaration body and may be
 * called once. Components retain their declaration-time key path, context and transformations.
 *
 * Only tree insertion is deferred: state and actions are declared immediately, and other side effects
 * are not rolled back. Call this outside renderOnly when [content] declares state or actions, so those
 * declarations also run during handling. An unused insertion function adds nothing to the tree.
 */
@OptIn(InternalDiscordToolKitApi::class)
@Suppress("UNCHECKED_CAST")
suspend fun <C : Component, S : ComponentScope<C>, R> S.captureComponents(
    content: suspend S.() -> R,
): Pair<R, ComponentScope<C>.() -> Unit> {
    val source = this as? ComponentBuilder<C>
        ?: error("This operation requires a scope supplied by the menu runtime")
    source.checkMutation()
    check(!source.transaction.executingAction) { "Deferred components require an active declaration body" }
    val permit = checkNotNull(ActionExecution.currentBodyPermit()) {
        "Deferred components require an active declaration body"
    }
    val (result, nodes) = source.captureNodes { content() }
    var applied = false
    val apply: ComponentScope<C>.() -> Unit = {
        val target = this as? ComponentBuilder<C>
            ?: error("This operation requires a scope supplied by the menu runtime")
        target.checkMutation()
        check(!target.transaction.executingAction) { "Deferred components require an active declaration body" }
        check(ActionExecution.currentBodyPermit() === permit) {
            "Deferred components must be applied in the declaration body where they were declared"
        }
        check(target.transaction === source.transaction && target.pass === source.pass) {
            "Deferred components must be applied in the execution pass where they were declared"
        }
        check(!applied) { "Deferred components may only be applied once" }
        nodes.forEach { target.append(it) }
        applied = true
    }
    return result to apply
}
