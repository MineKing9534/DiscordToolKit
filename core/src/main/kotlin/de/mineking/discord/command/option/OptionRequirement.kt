package de.mineking.discord.command.option

import de.mineking.discord.command.SlashCommandBuilder
import de.mineking.discord.command.runtime.CommandOptionScope

/**
 * Fixes presence and decoded nullability when an option is registered.
 * [V] is the decoded input type; [T] is the exposed value type selected by [required] or [optional].
 */
sealed class OptionRequirement<V, T> {
    internal abstract val isRequired: Boolean
    internal abstract suspend fun resolve(value: V?, name: String, scope: CommandOptionScope): T

    /** Adapts non-null input while preserving presence and the exposed result type. Missing input is not transformed. */
    fun <W : Any> mapInput(transform: suspend CommandOptionScope.(W) -> V): OptionRequirement<W, T> = Mapped(this, transform)

    private class Mapped<W : Any, V, T>(
        private val original: OptionRequirement<V, T>,
        private val transform: suspend CommandOptionScope.(W) -> V,
    ) : OptionRequirement<W, T>() {
        override val isRequired: Boolean get() = original.isRequired

        override suspend fun resolve(value: W?, name: String, scope: CommandOptionScope): T =
            original.resolve(value?.let { scope.transform(it) }, name, scope)
    }

    internal class Required<V : Any> : OptionRequirement<V, V>() {
        override val isRequired: Boolean = true
        override suspend fun resolve(value: V?, name: String, scope: CommandOptionScope): V =
            requireNotNull(value) { "Required option '$name' is missing" }
    }

    internal class Optional<V : Any> : OptionRequirement<V, V?>() {
        override val isRequired: Boolean = false
        override suspend fun resolve(value: V?, name: String, scope: CommandOptionScope): V? = value
    }

    internal class OptionalWithDefault<V, D, T>(
        private val default: suspend CommandOptionScope.() -> D,
    ) : OptionRequirement<V, T>() where V : T, D : T {
        override val isRequired: Boolean = false
        override suspend fun resolve(value: V?, name: String, scope: CommandOptionScope): T =
            value ?: with(scope) { default() }
    }
}

/** Requires a value and exposes it without nullability. */
context(_: SlashCommandBuilder)
fun <V : Any> required(): OptionRequirement<V, V> = OptionRequirement.Required()

/** Allows an omitted value and exposes it as null. */
context(_: SlashCommandBuilder)
fun <V : Any> optional(): OptionRequirement<V, V?> = OptionRequirement.Optional()

/** Allows an omitted value and exposes [default] when absent, while keeping the Discord option optional. The result type is inferred as a common supertype of input and default. */
context(_: SlashCommandBuilder)
fun <V, D, T> optional(default: D): OptionRequirement<V, T>
    where V : T, D : T = OptionRequirement.OptionalWithDefault { default }

/** Allows an omitted value and evaluates [default] only when it is missing. The suspending supplier has [CommandOptionScope] as its receiver; the result type is inferred as a common supertype of input and default. */
context(_: SlashCommandBuilder)
fun <V, D, T> optional(default: suspend CommandOptionScope.() -> D): OptionRequirement<V, T>
    where V : T, D : T = OptionRequirement.OptionalWithDefault(default)
