package de.mineking.discord.command.internal.declaration

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.option.ChoiceOptionBuilder
import de.mineking.discord.command.option.CommandChoice
import de.mineking.discord.command.option.IntegerOptionBuilder
import de.mineking.discord.command.option.LongOptionBuilder
import de.mineking.discord.command.option.NumberOptionBuilder
import de.mineking.discord.command.option.StringOptionBuilder
import de.mineking.discord.command.runtime.AutocompleteScope
import net.dv8tion.jda.api.interactions.commands.OptionType

internal fun stringOptionDefinition(
    lifetime: DeclarationLifetime,
    name: String,
    description: LocalizedString,
    required: Boolean,
    configure: StringOptionBuilder.() -> Unit,
): OptionDefinition {
    val builder = lifetime.configureOption(::StringOptionBuilder, configure)
    return OptionDefinition(
        name,
        description,
        OptionType.STRING,
        required,
        builder.minLength,
        builder.maxLength,
        choices = frozen(builder.choices),
        autocomplete = builder.completion,
    )
}

internal fun integerOptionDefinition(
    lifetime: DeclarationLifetime,
    name: String,
    description: LocalizedString,
    required: Boolean,
    configure: IntegerOptionBuilder.() -> Unit,
): OptionDefinition {
    val builder = lifetime.configureOption(::IntegerOptionBuilder, configure)
    val completion: (suspend AutocompleteScope.() -> List<CommandChoice<*>>)? = builder.completion?.let { handler ->
        { handler(this).map { CommandChoice(it.value.toLong(), it.label) } }
    }
    return OptionDefinition(
        name,
        description,
        OptionType.INTEGER,
        required,
        minValue = (builder.minValue ?: Int.MIN_VALUE).toLong(),
        maxValue = (builder.maxValue ?: Int.MAX_VALUE).toLong(),
        choices = frozen(builder.choices.map { CommandChoice(it.value.toLong(), it.label) }),
        autocomplete = completion,
    )
}

internal fun longOptionDefinition(
    lifetime: DeclarationLifetime,
    name: String,
    description: LocalizedString,
    required: Boolean,
    configure: LongOptionBuilder.() -> Unit,
): OptionDefinition {
    val builder = lifetime.configureOption(::LongOptionBuilder, configure)
    return OptionDefinition(
        name,
        description,
        OptionType.INTEGER,
        required,
        minValue = builder.minValue,
        maxValue = builder.maxValue,
        choices = frozen(builder.choices),
        autocomplete = builder.completion,
    )
}

internal fun numberOptionDefinition(
    lifetime: DeclarationLifetime,
    name: String,
    description: LocalizedString,
    required: Boolean,
    configure: NumberOptionBuilder.() -> Unit,
): OptionDefinition {
    val builder = lifetime.configureOption(::NumberOptionBuilder, configure)
    return OptionDefinition(
        name,
        description,
        OptionType.NUMBER,
        required,
        minValue = builder.minValue,
        maxValue = builder.maxValue,
        choices = frozen(builder.choices),
        autocomplete = builder.completion,
    )
}

private fun <B : ChoiceOptionBuilder<*>> DeclarationLifetime.configureOption(
    create: (DeclarationLifetime) -> B,
    configure: B.() -> Unit,
): B {
    checkOpen()
    val childLifetime = DeclarationLifetime()
    val builder = create(childLifetime)
    try {
        builder.configure()
    } finally {
        childLifetime.close()
    }
    return builder
}
