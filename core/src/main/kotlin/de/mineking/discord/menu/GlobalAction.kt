package de.mineking.discord.menu

import de.mineking.discord.menu.internal.ActionOwner
import de.mineking.discord.menu.runtime.MenuRuntime
import kotlinx.serialization.serializer
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import kotlin.reflect.typeOf

/** Startup-only action declaration capability; deliberately has no menu state or context. */
class GlobalActionScope internal constructor(internal val owner: ActionOwner.Global) : ActionDeclarationScope {
    internal var active = true
}

/** Registers reusable actions and adapters in a runtime-owned namespace, returning the block's result. */
fun <R> MenuRuntime.globalActions(namespace: String, block: GlobalActionScope.() -> R): R {
    require(namespace.isNotBlank() && '/' !in namespace) { "Global action namespaces must be nonempty and cannot contain '/'" }
    return declareGlobalActions(namespace, block)
}

@PublishedApi
internal fun <R> MenuRuntime.declareGlobalActions(namespace: String, block: GlobalActionScope.() -> R): R {
    globalActions.checkOpen()
    val scope = GlobalActionScope(ActionOwner.Global(globalActions, namespace))
    return try {
        scope.block()
    } finally {
        scope.active = false
    }
}

/** Convenience registration in the runtime's root action namespace. */
inline fun <reified E : GenericInteractionCreateEvent, reified P> MenuRuntime.globalAction(
    key: String,
    defer: Defer = Defer.Edit,
    noinline block: suspend ActionScope<E>.(P) -> Unit,
): Action<E, P> = declareGlobalActions("") {
    createAction(key, E::class.java, typeOf<P>(), { serializer<P>() }, defer, block)
}

@JvmName("globalUnitAction")
inline fun <reified E : GenericInteractionCreateEvent> MenuRuntime.globalAction(
    key: String,
    defer: Defer = Defer.Edit,
    noinline block: suspend ActionScope<E>.() -> Unit,
): Action<E, Unit> = globalAction<E, Unit>(key, defer) { block() }
