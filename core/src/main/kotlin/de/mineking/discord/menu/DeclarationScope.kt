package de.mineking.discord.menu

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.internal.declareAction
import de.mineking.discord.menu.state.CacheKey
import de.mineking.discord.menu.state.MemoryKey
import de.mineking.discord.menu.state.MutableState
import de.mineking.discord.menu.state.declareState
import kotlinx.serialization.KSerializer
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import kotlin.reflect.KType

/** Action declarations and adapters, independent of menu state or an execution context. */
@MenuDsl
interface ActionDeclarationScope {
    /** Backing API for reified declarations; the codec supplier is lazy. */
    fun <E : GenericInteractionCreateEvent, P> createAction(
        key: String,
        eventType: Class<E>,
        inputType: KType,
        codec: () -> KSerializer<P>,
        defer: Defer = Defer.Edit,
        block: suspend ActionScope<E>.(P) -> Unit,
    ): Action<E, P> = declareAction(key, eventType, inputType, codec, defer, block)
}

/** Builder-only declarations. Handlers expose MenuScope without declaration capabilities. */
@MenuDsl
interface DeclarationScope : MenuScope, ActionDeclarationScope {
    /** Initializes runtime memory atomically if absent, including null values. Exceptions are not cached. */
    suspend fun <T> memory(key: MemoryKey<T>, initial: suspend () -> T): T = memory.getOrPut(key, initial)

    /** Initializes a transaction-local value if absent. Intended for sequential, suspending declarations. */
    suspend fun <T> cache(key: CacheKey<T>, initial: suspend () -> T): T = cache.getOrPut(key, initial)

    @OptIn(InternalDiscordToolKitApi::class)
    fun <T> stateWithSerializer(key: String, serializer: KSerializer<T>, initial: () -> T): MutableState<T> =
        execution().declareState(key, serializer, initial)
}
