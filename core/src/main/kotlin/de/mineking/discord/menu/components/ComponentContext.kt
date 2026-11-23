package de.mineking.discord.menu.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.MenuEnvironment
import de.mineking.discord.menu.MenuScope
import de.mineking.discord.menu.execution

/** Keys use identity, so unrelated properties with the same value type never collide. */
class ContextKey<T>(val defaultValue: T)

sealed interface ContextValue<out T> {
    data object Inherit : ContextValue<Nothing>
    data class Value<T>(val value: T) : ContextValue<T>
}

/** A type-safe binding accepted by provideContext. Construct bindings with `key provides value`. */
class ContextBinding<T> internal constructor(private val key: ContextKey<T>, private val value: ContextValue<T>) {
    @OptIn(InternalDiscordToolKitApi::class)
    internal fun applyTo(context: ComponentContext): ComponentContext = context.with(key, value)
}

/** An explicit override, including null for nullable keys. */
infix fun <T> ContextKey<T>.provides(value: T): ContextBinding<T> =
    ContextBinding(this, ContextValue.Value(value))

/** Supplies an explicit value or keeps the current inherited value. */
infix fun <T> ContextKey<T>.provides(value: ContextValue<T>): ContextBinding<T> = ContextBinding(this, value)

/** Null inherits instead of supplying an explicit override for a non-null key. */
infix fun <T : Any> ContextKey<T>.providesOrInherit(value: T?): ContextBinding<T> =
    ContextBinding(this, value?.let { ContextValue.Value(it) } ?: ContextValue.Inherit)

/** Returns true when the condition holds, otherwise null. */
fun onlyIf(condition: Boolean): Boolean? = if (condition) true else null

/** Returns true for this value, otherwise null to inherit a surrounding override. */
fun Boolean.orInherit(): Boolean? = onlyIf(this)

/** Immutable, execution-local properties. These values are not serialized into menu state. */
class ComponentContext private constructor(
    private val parent: ComponentContext?,
    private val entries: Map<ContextKey<*>, Any?>,
) {
    @Suppress("UNCHECKED_CAST")
    operator fun <T> get(key: ContextKey<T>): T = when {
        entries.containsKey(key) -> entries[key] as T
        parent != null -> parent[key]
        else -> key.defaultValue
    }

    @InternalDiscordToolKitApi
    fun <T> with(key: ContextKey<T>, value: ContextValue<T>): ComponentContext = when (value) {
        ContextValue.Inherit -> this
        is ContextValue.Value -> ComponentContext(this, mapOf(key to value.value))
    }

    companion object {
        val Empty = ComponentContext(null, emptyMap())
    }
}

object ComponentContextKeys {
    val Disabled = ContextKey(false)
    val Transformer = ContextKey<ComponentTransformer> { it }
}

/** Reads the nearest override in the current builder or handler, or this key's default. */
context(scope: MenuEnvironment)
val <T> ContextKey<T>.value: T
    get() = scope.componentContext[this]

/** Applies bindings left to right; later explicit values for the same key take precedence. */
@OptIn(InternalDiscordToolKitApi::class)
suspend fun <S : MenuScope> S.provideContext(vararg bindings: ContextBinding<*>, content: suspend S.() -> Unit) {
    val scope = execution()
    val previous = scope.componentContext
    scope.componentContext = bindings.fold(previous) { context, binding -> binding.applyTo(context) }
    try {
        content()
    } finally {
        scope.componentContext = previous
    }
}

/** null means inherit; false explicitly re-enables controls within a disabled parent. */
suspend fun <S : MenuScope> S.withDisabled(
    disabled: Boolean?,
    content: suspend S.() -> Unit,
) = provideContext(ComponentContextKeys.Disabled providesOrInherit disabled) {
    content()
}

suspend fun <S : MenuScope> S.disabledIf(
    disabled: Boolean,
    content: suspend S.() -> Unit,
) {
    withDisabled(onlyIf(disabled)) {
        content()
    }
}

/** Local values take precedence over context. Capture the result before deferring component construction. */
internal fun MenuScope.effectiveDisabled(disabled: Boolean? = null): Boolean = disabled ?: componentContext[ComponentContextKeys.Disabled]
