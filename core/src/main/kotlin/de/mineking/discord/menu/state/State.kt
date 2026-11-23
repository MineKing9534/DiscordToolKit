@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package de.mineking.discord.menu.state

import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.ExecutionScope
import de.mineking.discord.menu.Menu
import de.mineking.discord.menu.MenuScope
import de.mineking.discord.menu.RememberAddress
import de.mineking.discord.menu.action
import de.mineking.discord.menu.internal.MenuSnapshot
import de.mineking.discord.menu.internal.ParentSnapshot
import de.mineking.discord.menu.internal.valueFormat
import de.mineking.discord.menu.message.MessageRenderPass
import de.mineking.discord.menu.runtime.ActionExecution
import de.mineking.discord.menu.runtime.BodyPermit
import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuReply
import de.mineking.discord.menu.runtime.MenuRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import java.util.Collections
import kotlin.reflect.KProperty

internal class StateTransaction(
    val snapshot: MenuSnapshot,
    val creating: Boolean,
    val input: Any? = null,
    val runtime: MenuRuntime,
    var menu: Menu<*>,
) {
    private val hierarchy = snapshot.parents.map { it.menuId } + snapshot.menuId
    private val owners = mutableMapOf<Int, String>()
    val values = linkedMapOf<Int, ByteArray>().apply {
        for ((menuId, state) in snapshot.parents + ParentSnapshot(snapshot.menuId, snapshot.state)) {
            for ((key, value) in state) {
                owners[key] = menuId
                put(key, value.copyOf())
            }
        }
    }
    private val original = values.mapValues { it.value.copyOf() }
    val remembered: MutableMap<RememberAddress, Any?> = Collections.synchronizedMap(mutableMapOf())

    @Volatile
    var executingAction = false
    var renderRequested = false
    private val replyLock = Any()
    private var replyState: ReplyState = ReplyState.Empty
    val reply: MenuReply? get() = synchronized(replyLock) { (replyState as? ReplyState.Ready)?.reply }
    val hasReply: Boolean get() = synchronized(replyLock) { replyState != ReplyState.Empty }
    val canUpdateSource: Boolean get() = synchronized(replyLock) { replyState.allowsSourceUpdate }
    var sourceDelivered = false

    fun endActionBody(permit: BodyPermit) = synchronized(replyLock) {
        permit.active = false
        executingAction = false
    }

    fun reserveReply(allowsSourceUpdate: Boolean, permit: BodyPermit?) = synchronized(replyLock) {
        check(allowsSourceUpdate || (executingAction && permit?.active == true && !sourceDelivered)) {
            "Modal and replacement replies must be reserved before the action body ends"
        }
        check(replyState == ReplyState.Empty) { "Only one explicit menu reply is allowed per action" }
        replyState = ReplyState.Preparing(allowsSourceUpdate)
    }

    fun publishReply(reply: MenuReply) = synchronized(replyLock) {
        val preparing = replyState
        check(preparing is ReplyState.Preparing) { "Reply was not reserved or was already prepared" }
        replyState = ReplyState.Ready(reply, preparing.allowsSourceUpdate)
    }

    fun releaseReply() = synchronized(replyLock) {
        check(replyState is ReplyState.Preparing) { "Cannot release a prepared reply" }
        replyState = ReplyState.Empty
    }

    private sealed interface ReplyState {
        val allowsSourceUpdate: Boolean

        data object Empty : ReplyState {
            override val allowsSourceUpdate = true
        }
        data class Preparing(override val allowsSourceUpdate: Boolean) : ReplyState
        data class Ready(val reply: MenuReply, override val allowsSourceUpdate: Boolean) : ReplyState
    }

    /** Binding uses the executing body, which may differ from an inherited action's declaration phase. */
    var reconstructingDeclarations: Boolean = false
        private set

    @Volatile
    var activePhase: MenuPhase? = null
        private set

    var initializing: Boolean = false
        private set

    private var initializingStateIds: Set<Int> = emptySet()

    suspend fun <T> duringDeclarations(phase: MenuPhase, body: suspend () -> T): T {
        val previous = reconstructingDeclarations
        val previousPhase = activePhase
        synchronized(this) {
            reconstructingDeclarations = phase == MenuPhase.Handle
            activePhase = phase
        }
        val permit = BodyPermit(this, render = phase == MenuPhase.Render)
        return try {
            // Seed the key first: installing a brand-new Copyable element copies it as a child.
            // Replacing the framework's denied element explicitly installs trusted body authority.
            withContext(ActionExecution()) {
                withContext(ActionExecution(permit)) {
                    try {
                        body()
                    } finally {
                        permit.active = false
                    }
                }
            }
        } finally {
            synchronized(this) {
                reconstructingDeclarations = previous
                activePhase = previousPhase
            }
        }
    }

    suspend fun <T> duringInitialization(stateIds: Set<Int>, body: suspend () -> T): T {
        check(creating && activePhase == MenuPhase.Render) {
            "Menu initialization is only available during creation rendering"
        }
        check(!initializing) { "Menu initialization blocks cannot be nested" }
        val previousStateIds = initializingStateIds
        initializing = true
        initializingStateIds = stateIds
        return try {
            body()
        } finally {
            initializing = false
            initializingStateIds = previousStateIds
        }
    }

    val changed: Boolean
        get() = original.keys != values.keys || original.any { (key, value) ->
            !value.contentEquals(values[key])
        }

    @Synchronized
    fun <T> initialize(key: StateKey, owner: String, serializer: KSerializer<T>, initializer: () -> T) {
        if (key.id !in values) {
            values[key.id] = valueFormat.encodeToByteArray(serializer, initializer())
            owners[key.id] = owner
        } else if (owners[key.id] != owner) {
            throw InvalidMenuState("State '${key.path}' belongs to a different menu")
        }
    }

    /** Projects one menu's complete state, including dormant entries, without leaking descendant-local values. */
    @Synchronized
    fun snapshotFor(menuId: String = snapshot.menuId): MenuSnapshot {
        val index = hierarchy.indexOf(menuId)
        check(index >= 0) { "Menu '$menuId' is not an ancestor of '${snapshot.menuId}'" }
        fun stateFor(id: String) = values.filterKeys { owners[it] == id }.mapValues { it.value.copyOf() }
        return MenuSnapshot(
            menuId,
            stateFor(menuId),
            parents = hierarchy.take(index).map { ParentSnapshot(it, stateFor(it)) },
        )
    }

    @Synchronized
    fun <T> read(key: StateKey, serializer: KSerializer<T>): T = try {
        valueFormat.decodeFromByteArray(serializer, values.getValue(key.id))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        throw InvalidMenuState(
            "Cannot decode state '${key.path}'; check the declaration's serializer or recreate the menu",
            e,
        )
    }

    @Synchronized
    fun <T> write(key: StateKey, serializer: KSerializer<T>, value: T) {
        check(ActionExecution.allows(this, allowReconstruction = true)) {
            "State may only be assigned during rendering, handler reconstruction, inside an action, or in a modal submission"
        }
        if (initializing) {
            check(key.id in initializingStateIds) {
                "Only state declared before a menu initialization block may be assigned during initialization"
            }
        }
        values[key.id] = valueFormat.encodeToByteArray(serializer, value)
    }
}

/** A read-only view of execution-bound persistent state. Delegation only reads [value]. */
interface State<out T> {
    val key: StateKey
    val value: T

    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = value
}

inline fun <reified T> DeclarationScope.assignAction(state: MutableState<T>) = action<GenericInteractionCreateEvent, T>("assign-${state.key.path}") {
    state.value = it
}

/** Mutable persistent state. Assignments are allowed during rendering, actions, modal submissions, or menu initialization. */
interface MutableState<T> : State<T> {
    override var value: T

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        this.value = value
    }
}

/**
 * The backing handle of a local property delegated to [MutableState].
 * Available in menu bodies, components and callbacks through [MenuScope].
 * Requires the optional DiscordToolKit compiler plugin; this getter is replaced without reading the property value.
 * Read-only [State] delegates and widened property types are not supported.
 */
@Suppress("UnusedReceiverParameter")
context(_: MenuScope)
val <T> T.ref: MutableState<T>
    get() = error("State .ref requires the DiscordToolKit compiler plugin; apply the DiscordToolKit Gradle plugin or retain the state handle explicitly")

private class TransactionMutableState<T>(
    private val transaction: StateTransaction,
    override val key: StateKey,
    private val serializer: KSerializer<T>,
) : MutableState<T> {
    override var value: T
        get() = transaction.read(key, serializer)
        set(value) = transaction.write(key, serializer, value)
}

/** Registers and restores a slot once, independently of whether its handle is delegated. */
internal fun <T> ExecutionScope.declareState(key: String, serializer: KSerializer<T>, initializer: () -> T): MutableState<T> {
    val boundKey = bindState(key)
    transaction.initialize(boundKey, checkNotNull(pass?.menu).id, serializer, initializer)
    // Validate restored values before an action can observe them.
    transaction.read(boundKey, serializer)
    return TransactionMutableState(transaction, boundKey, serializer)
}

private fun ExecutionScope.bindState(key: String): StateKey {
    val current = checkNotNull(pass) { "Declare persistent state in the menu body" }
    check(current !is MessageRenderPass || !current.globalActionsOnly) {
        "Global reply helpers do not support persistent state; use memory instead"
    }
    check(!transaction.executingAction) { "Declare state before executing an action" }
    check(!transaction.initializing) { "Declare state outside menu initialization blocks" }
    val path = scoped(key)
    val id = stateKeyId(path)
    val previous = current.declarations.putIfAbsent(id, path)
    check(previous == null) {
        if (previous == path) {
            "Duplicate state declaration '$path'; use key(...) for component instances"
        } else {
            "State key hash collision between '$previous' and '$path'; choose a different explicit state key"
        }
    }
    return StateKey(id, path)
}
