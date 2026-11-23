package de.mineking.discord.command.internal.declaration

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.option.CommandChoice
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.OptionType
import java.util.Locale

internal fun validateSettings(settings: RootSettings, target: CommandTarget) {
    require(settings.contexts.isNotEmpty() && settings.integrations.isNotEmpty()) {
        "Root contexts and integration types must not be empty"
    }
    if (target is CommandTarget.Guild) {
        require(settings.contexts == setOf(InteractionContextType.GUILD) && settings.integrations == setOf(IntegrationType.GUILD_INSTALL)) {
            "Guild commands only support GUILD context and GUILD_INSTALL integration"
        }
    }
}

internal fun validateName(name: String) {
    require(name.length in 1..32 && name == name.lowercase(Locale.ROOT) && name.matches(Regex("(?U)[\\w-]+"))) {
        "Invalid canonical command/option name '$name'; expected 1–32 lowercase Unicode word characters or hyphens"
    }
}

internal fun validateText(text: LocalizedString, min: Int, max: Int, kind: String) {
    require(text.defaultValue.length in min..max) { "$kind must contain $min–$max characters" }
    for ((locale, value) in text.translations) {
        require(locale != DiscordLocale.UNKNOWN && value.length in min..max) { "$kind has an invalid translation for $locale" }
    }
}

internal fun validateOption(option: OptionDefinition) {
    validateName(option.name)
    validateText(option.description, 1, 100, "Option description")
    require(option.choices.size <= 25) { "An option supports at most 25 choices" }
    require(option.autocomplete == null || option.choices.isEmpty()) { "Choices and autocomplete cannot be combined" }
    require(option.minLength == null || option.minLength in 0..MaxCommandStringLength) { "Invalid minimum string length" }
    require(option.maxLength == null || option.maxLength in 1..MaxCommandStringLength) { "Invalid maximum string length" }
    require((option.minLength ?: 0) <= (option.maxLength ?: MaxCommandStringLength)) { "Minimum string length exceeds maximum" }
    for (bound in listOfNotNull(option.minValue, option.maxValue)) {
        val valid = if (bound is Long) {
            bound in -MaxCommandInteger..MaxCommandInteger
        } else {
            bound.toDouble().isFinite() && bound.toDouble() in -MaxCommandNumber..MaxCommandNumber
        }
        require(valid) { "Numeric bound exceeds Discord's range" }
    }
    val ordered = if (option.type == OptionType.INTEGER) {
        (option.minValue?.toLong() ?: -MaxCommandInteger) <= (option.maxValue?.toLong() ?: MaxCommandInteger)
    } else {
        (option.minValue?.toDouble() ?: -MaxCommandNumber) <= (option.maxValue?.toDouble() ?: MaxCommandNumber)
    }
    require(ordered) { "Minimum numeric value exceeds maximum" }
    validateOptionChoices(option, option.choices)
}

internal fun validateOptionChoices(option: OptionDefinition, choices: List<CommandChoice<*>>) {
    validateChoices(option.type, choices)
    for (choice in choices) {
        when (val value = choice.value) {
            is Long -> require(
                value >= (option.minValue?.toLong() ?: -MaxCommandInteger) &&
                    value <= (option.maxValue?.toLong() ?: MaxCommandInteger),
            ) { "Choice exceeds option bounds" }
            is Double -> require(
                value >= (option.minValue?.toDouble() ?: -MaxCommandNumber) &&
                    value <= (option.maxValue?.toDouble() ?: MaxCommandNumber),
            ) { "Choice exceeds option bounds" }
            is String -> require(value.length >= (option.minLength ?: 0) && value.length <= (option.maxLength ?: MaxCommandStringLength)) {
                "Choice exceeds option string bounds"
            }
        }
    }
}

internal fun validateChoices(type: OptionType, choices: List<CommandChoice<*>>) {
    require(choices.size <= 25) { "At most 25 choices may be returned" }
    val values = mutableSetOf<Any?>()
    for (choice in choices) {
        validateText(choice.label, 1, 100, "Choice label")
        require(values.add(choice.value)) { "Duplicate choice value '${choice.value}'" }
        when (type) {
            OptionType.STRING -> require(choice.value is String && choice.value.length <= 100) { "Invalid string choice" }
            OptionType.INTEGER -> require(choice.value is Long && choice.value in -MaxCommandInteger..MaxCommandInteger) {
                "Invalid integer choice"
            }
            OptionType.NUMBER -> require(
                choice.value is Double &&
                    choice.value.isFinite() &&
                    choice.value in -MaxCommandNumber..MaxCommandNumber,
            ) { "Invalid numeric choice" }
            else -> error("Choices are not supported for $type")
        }
    }
}

internal const val MaxCommandStringLength = 6000
internal const val MaxCommandInteger = 9_007_199_254_740_991L
internal const val MaxCommandNumber = 9_007_199_254_740_991.0
