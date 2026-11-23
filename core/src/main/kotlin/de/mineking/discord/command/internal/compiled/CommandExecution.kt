package de.mineking.discord.command.internal.compiled

import de.mineking.discord.command.internal.declaration.MaxCommandInteger
import de.mineking.discord.command.internal.declaration.MaxCommandNumber
import de.mineking.discord.command.internal.declaration.MaxCommandStringLength
import de.mineking.discord.command.internal.declaration.OptionDefinition
import de.mineking.discord.command.option.CommandChoice
import de.mineking.discord.command.runtime.CommandTransportException
import kotlinx.coroutines.CancellationException
import net.dv8tion.jda.api.interactions.commands.Command
import net.dv8tion.jda.api.interactions.commands.OptionMapping
import net.dv8tion.jda.api.interactions.commands.OptionType

internal suspend fun <T> transport(block: suspend () -> T): T = try {
    block()
} catch (cause: CancellationException) {
    throw cause
} catch (cause: CommandTransportException) {
    throw cause
} catch (cause: Exception) {
    throw CommandTransportException(cause)
}

internal class IncompleteCommandOptionException(cause: Exception) : RuntimeException(cause)

internal fun validateMapping(definition: OptionDefinition, mapping: OptionMapping) {
    require(mapping.type == definition.type) { "Unexpected option type ${mapping.type}; expected ${definition.type}" }
    when (definition.type) {
        OptionType.STRING -> {
            val value = mapping.asString
            require(
                value.length >= (definition.minLength ?: 0) && value.length <= (definition.maxLength ?: MaxCommandStringLength),
            ) { "String option is out of range" }
        }
        OptionType.INTEGER -> {
            val value = mapping.asLong
            require(
                value in -MaxCommandInteger..MaxCommandInteger &&
                    value >= (definition.minValue?.toLong() ?: -MaxCommandInteger) &&
                    value <= (definition.maxValue?.toLong() ?: MaxCommandInteger),
            ) { "Integer option is out of range" }
        }
        OptionType.NUMBER -> {
            val value = mapping.asDouble
            require(
                value.isFinite() && value >= (definition.minValue?.toDouble() ?: -MaxCommandNumber) &&
                    value <= (definition.maxValue?.toDouble() ?: MaxCommandNumber),
            ) { "Numeric option is out of range" }
        }
        OptionType.CHANNEL -> {
            require(definition.channelTypes.isEmpty() || mapping.asChannel.type in definition.channelTypes) { "Unexpected channel type" }
        }
        else -> Unit
    }
    validateChoice(definition, mapping)
}

private fun validateChoice(definition: OptionDefinition, mapping: OptionMapping) {
    if (definition.choices.isNotEmpty()) {
        val value: Any = when (definition.type) {
            OptionType.STRING -> mapping.asString
            OptionType.INTEGER -> mapping.asLong
            else -> mapping.asDouble
        }
        require(definition.choices.any { it.value == value }) { "Value is not one of the declared choices" }
    }
}

/** Avoids truncating oversized partial autocomplete input as well as ordinary command values. */
internal fun OptionMapping.checkedInt(): Int {
    val value = asLong
    require(value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "Integer option is out of Int range" }
    return value.toInt()
}

internal fun choiceData(choice: CommandChoice<*>): Command.Choice {
    val result = when (val value = choice.value) {
        is String -> Command.Choice(choice.label.defaultValue, value)
        is Long -> Command.Choice(choice.label.defaultValue, value)
        is Double -> Command.Choice(choice.label.defaultValue, value)
        else -> error("Unsupported choice type")
    }
    return result.setNameLocalizations(choice.label.translations)
}
