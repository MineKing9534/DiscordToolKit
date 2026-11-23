package de.mineking.discord.menu

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.interaction.InteractionScope
import de.mineking.discord.menu.components.ComponentBuilder
import de.mineking.discord.menu.components.ComponentContext
import de.mineking.discord.menu.internal.RenderPass
import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.state.MemoryKey
import de.mineking.discord.menu.state.StateTransaction
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.interactions.Interaction

/** Context, memoization and runtime memory shared by builders and action handlers. */
@MenuDsl
interface MenuScope : MenuEnvironment {
    val phase: MenuPhase
    override val jda: JDA

    override fun requireInteraction(): Interaction

    /** Reads the key's value initialized by [remember] or written by [rememberValue]; throws if absent. */
    fun <T> rememberedValue(key: RememberKey<T>): T

    /** Replaces the key's value for the rest of this execution transaction, including its final render. */
    fun <T> rememberValue(key: RememberKey<T>, value: T)

    /**
     * Removes the cached value in this menu and scope. The next [remember] call runs its initializer again.
     * Missing keys are ignored. Does not request a rerender.
     */
    fun invalidateRememberedValue(key: RememberKey<*>)

    /**
     * Gets runtime-owned memory with explicit sharing. Successful initialization is atomic, including null values.
     * Initializers are synchronous; exceptions are not cached. Mutations do not persist or request a rerender.
     * Mutable values must provide their own concurrency safety.
     */
    fun <T> memory(key: MemoryKey<T>, initial: () -> T): T
}

/**
 * A typed, identity-based key for values cached within one menu execution transaction and scope.
 * Reuse the same instance across declarations and action handlers, including reconstruction and rerendering.
 * Creating a new key creates a separate cache entry, even when its value type is the same.
 */
class RememberKey<T>

internal data class RememberAddress(val menuId: String, val path: List<String>, val key: RememberKey<*>)

/** Initializes a value once per key and transaction. Available in menu declarations, not action handlers. */
@OptIn(InternalDiscordToolKitApi::class)
suspend fun <T> DeclarationScope.remember(
    key: RememberKey<T>,
    block: suspend () -> T,
): T = execution().rememberInternal(key, block)

open class ExecutionScope internal constructor(
    internal val transaction: StateTransaction,
    final override val context: MenuContext,
    final override val phase: MenuPhase,
    internal var path: List<String>,
    internal open val pass: RenderPass?,
    final override var componentContext: ComponentContext = ComponentContext.Empty,
    private val memoryMenuId: String = pass?.menu?.id ?: transaction.menu.id,
) : MenuScope {
    override val interaction: Interaction? get() = context.interaction
    override val jda: JDA get() = context.jda
    override fun requireInteraction(): Interaction = requireNotNull(interaction) { "This execution has no interaction" }

    internal fun scoped(key: String): String {
        require(key.isNotEmpty() && '/' !in key) { "Keys must be nonempty and cannot contain '/'" }
        return (path + key).joinToString("/")
    }

    /** Cached only for this interaction, including its callback and final render. */
    @Suppress("UNCHECKED_CAST")
    internal suspend fun <T> rememberInternal(key: RememberKey<T>, block: suspend () -> T): T {
        val address = RememberAddress(memoryMenuId, path.toList(), key)
        if (address in transaction.remembered) return transaction.remembered[address] as T
        return block().also { transaction.remembered[address] = it }
    }

    @Suppress("UNCHECKED_CAST")
    final override fun <T> rememberedValue(key: RememberKey<T>): T {
        val address = RememberAddress(memoryMenuId, path.toList(), key)
        check(address in transaction.remembered) { "No remembered value for key '$key'" }
        return transaction.remembered[address] as T
    }

    internal open fun checkMutation() = Unit

    final override fun <T> rememberValue(key: RememberKey<T>, value: T) {
        checkMutation()
        val address = RememberAddress(memoryMenuId, path.toList(), key)
        transaction.remembered[address] = value
    }

    final override fun invalidateRememberedValue(key: RememberKey<*>) {
        checkMutation()
        transaction.remembered.remove(RememberAddress(memoryMenuId, path.toList(), key))
    }

    final override fun <T> memory(key: MemoryKey<T>, initial: () -> T): T =
        transaction.runtime.memory.get(key, memoryMenuId, path, initial)
}

/** Typed initialization and persistent state shared by both kinds of menu roots. */
abstract class MenuRenderScope<I, C : Component> internal constructor(
    transaction: StateTransaction,
    context: MenuContext,
    phase: MenuPhase,
    pass: RenderPass,
) : ComponentBuilder<C>(transaction, context, phase, emptyList(), pass) {
    /**
     * Runs [block] only while this menu is being created, with access to its original input.
     * Declare state unconditionally before this call; the block may assign those previously declared handles.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun initialize(block: @MenuDsl suspend InputScope<I>.() -> Unit) {
        val currentPass = pass ?: return
        if (
            !transaction.creating ||
            transaction.activePhase != MenuPhase.Render ||
            currentPass.menu?.id != transaction.snapshot.menuId
        ) {
            return
        }

        transaction.duringInitialization(currentPass.declarations.keys.toSet()) {
            block(InputScope(transaction.input as I, interaction, jda))
        }
    }

    /** Defers access to the original input until this initializer is invoked during creation of its owning menu. */
    @Suppress("UNCHECKED_CAST")
    fun <T> fromInput(block: InputScope<I>.() -> T): () -> T = {
        if (!transaction.creating || pass?.menu?.id != transaction.snapshot.menuId) {
            throw InvalidMenuState(
                "Original menu input is only available during creation of its owning menu. " +
                    "Declare input-backed state unconditionally.",
            )
        }
        block(InputScope(transaction.input as I, interaction, jda))
    }
}

/** Preserves the exact component receiver type inside a keyed scope. */
@OptIn(InternalDiscordToolKitApi::class)
suspend fun <S : MenuScope> S.key(key: String, block: suspend S.() -> Unit) {
    val scope = execution()
    scope.scoped(key)
    val previous = scope.path

    try {
        scope.path += key
        block()
    } finally {
        scope.path = previous
    }
}

/** Runs presentation only for the visible menu during rendering, not while reconstructing its parents. */
@OptIn(InternalDiscordToolKitApi::class)
suspend fun <S : DeclarationScope> S.renderOnly(block: suspend S.() -> Unit) {
    if (execution().pass?.reconstructingParent == true) return
    renderOrElse(Unit, block)
}

/**
 * Calculates a value during rendering, including parent reconstruction; returns [default] during handling.
 * Use [renderOnly] for presentation that should not run while rendering a nested menu.
 * Preserves the receiver's component type. State and action declarations belong outside the block.
 */
@OptIn(InternalDiscordToolKitApi::class)
suspend fun <S : DeclarationScope, T> S.renderOrElse(default: T, block: suspend S.() -> T): T {
    if (phase != MenuPhase.Render) return default
    val pass = execution().pass ?: return block()

    return try {
        pass.presentationDepth++
        block()
    } finally {
        pass.presentationDepth--
    }
}

@InternalDiscordToolKitApi
fun MenuScope.execution(): ExecutionScope = this as? ExecutionScope
    ?: error("This operation requires a scope supplied by the menu runtime")

@DslMarker
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
annotation class MenuDsl

class InputScope<I> internal constructor(
    val input: I,
    override val interaction: Interaction?,
    override val jda: JDA,
) : InteractionScope<Interaction?>
