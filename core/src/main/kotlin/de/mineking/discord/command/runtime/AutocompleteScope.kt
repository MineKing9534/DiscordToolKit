package de.mineking.discord.command.runtime

import de.mineking.discord.command.CommandDsl
import de.mineking.discord.command.CommandRoute
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.internal.compiled.CompiledCommand
import de.mineking.discord.command.internal.compiled.IncompleteCommandOptionException
import de.mineking.discord.command.option.CommandOption
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent

/** Partial input only. Autocomplete cannot read required values or acknowledge an ordinary command reply. */
@CommandDsl
class AutocompleteScope internal constructor(
    override val interaction: CommandAutoCompleteInteractionEvent,
    mount: CompiledCommand,
) : CommandOptionScope {
    override val target: CommandTarget = mount.target
    override val logicalPath: String = mount.logicalPath
    override val route: CommandRoute = mount.route
    val focusedText: String get() = interaction.focusedOption.value
    private val owner = requireNotNull(mount.slash).owner
    private val values = java.util.IdentityHashMap<CommandOption<*>, Any?>()
    internal var active = true

    internal suspend fun <T> read(option: CommandOption<T>): T? {
        check(active) { "This autocomplete invocation is no longer active" }
        require(option.owner === owner) { "Option '${option.definition.name}' belongs to another command" }
        @Suppress("UNCHECKED_CAST")
        if (values.containsKey(option)) return values[option] as T?
        val value = interaction.getOption(option.definition.name)?.let { mapping ->
            try {
                option.provided(mapping, this)
            } catch (_: IncompleteCommandOptionException) {
                null // Incomplete native input is absent; application transforms still propagate failures.
            }.also { values[option] = it }
        }
        return value
    }
}
