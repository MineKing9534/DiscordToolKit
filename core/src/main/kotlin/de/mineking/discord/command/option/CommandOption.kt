package de.mineking.discord.command.option

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.internal.compiled.IncompleteCommandOptionException
import de.mineking.discord.command.internal.declaration.OptionDefinition
import de.mineking.discord.command.runtime.AutocompleteScope
import de.mineking.discord.command.runtime.CommandOptionScope
import de.mineking.discord.command.runtime.SlashCommandScope
import kotlinx.coroutines.CancellationException
import net.dv8tion.jda.api.interactions.commands.OptionMapping

/** An invocation-bound value. Handles belong to exactly one registered slash command. */
class CommandOption<T> internal constructor(
    internal val owner: Any,
    internal val definition: OptionDefinition,
    private val partialDecoder: (suspend (CommandOptionScope, OptionMapping) -> T)? = null,
    internal val decode: suspend (CommandOptionScope, OptionMapping?) -> T,
) {
    context(scope: SlashCommandScope)
    suspend fun value(): T = scope.read(this)

    context(scope: AutocompleteScope)
    suspend fun providedValue(): T? = scope.read(this)

    /** Changes the decoded value without altering the Discord option schema. */
    fun <R> map(transform: suspend CommandOptionScope.(T) -> R): CommandOption<R> = CommandOption(
        owner,
        definition,
        partialDecoder = { scope, mapping -> transform(scope, provided(mapping, scope)) },
    ) { scope, mapping -> transform(scope, decode(scope, mapping)) }

    internal suspend fun provided(mapping: OptionMapping, scope: CommandOptionScope): T {
        partialDecoder?.let { return it(scope, mapping) }
        return try {
            decode(scope, mapping)
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: IllegalArgumentException) {
            throw IncompleteCommandOptionException(cause)
        } catch (cause: IllegalStateException) {
            throw IncompleteCommandOptionException(cause)
        }
    }
}

/** Typed display label and unchanged native choice value. Autocomplete uses the invoking user's locale. */
class CommandChoice<T>(val value: T, val label: LocalizedString) {
    constructor(value: T, label: String) : this(value, LocalizedString(label))
}
