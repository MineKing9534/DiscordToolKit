package de.mineking.discord.extensions

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandDsl
import de.mineking.discord.command.SlashCommandBuilder
import de.mineking.discord.command.option.CommandChoice
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.command.option.OptionRequirement
import de.mineking.discord.command.option.StringOptionBuilder
import de.mineking.discord.command.runtime.AutocompleteScope
import kotlin.enums.enumEntries

@CommandDsl
class EnumOptionBuilder<E : Enum<E>> @PublishedApi internal constructor(private val delegate: StringOptionBuilder) {
    @PublishedApi
    internal var label: (E) -> String = { it.name }

    fun label(label: (E) -> String) {
        this.label = label
    }

    fun autocomplete(handler: suspend AutocompleteScope.() -> List<CommandChoice<E>>) {
        delegate.autocomplete {
            handler().map {
                CommandChoice(it.value.name, it.label)
            }
        }
    }
}

/** Registers enum names as string choices; the requirement selects required or nullable enum values. */
inline fun <reified E : Enum<E>, T> SlashCommandBuilder.enumOption(
    name: String,
    description: String,
    requirement: OptionRequirement<E, T>,
    crossinline configure: EnumOptionBuilder<E>.() -> Unit = {},
): CommandOption<T> = enumOption(name, LocalizedString(description), requirement, configure)

/** Registers enum names as string choices with a localized description. Labels do not change the stored enum names. */
inline fun <reified E : Enum<E>, T> SlashCommandBuilder.enumOption(
    name: String,
    description: LocalizedString,
    requirement: OptionRequirement<E, T>,
    crossinline configure: EnumOptionBuilder<E>.() -> Unit = {},
): CommandOption<T> = stringOption(
    name,
    description,
    requirement.mapInput { enumValueOf<E>(it) },
) {
    val builder = EnumOptionBuilder<E>(this)
    builder.configure()

    enumEntries<E>().forEach {
        choice(it.name, builder.label(it))
    }
}
