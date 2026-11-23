package de.mineking.discord.localization.validation.internal

import com.ibm.icu.text.MessageFormat
import com.ibm.icu.text.MessagePattern
import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.MessageSchema
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.time.Instant
import java.util.Date

/** A validated, locale-specific MF1 template. MessageFormat instances are cloned for concurrent calls. */
internal class Mf1Message(
    source: String,
    locale: DiscordLocale,
    schema: BundleSchema,
    message: MessageSchema,
) {
    private val formatter: MessageFormat
    private val key = "${schema.namespace}.${message.key}"
    private val names: Map<String, String>
    private val selectNames: Map<String, String>
    private val properties = message.properties.associateBy { it.path }

    init {
        try {
            val parsed = Mf1Pattern(source)
            val pattern = parsed.pattern
            names = parsed.names
            val arguments = (schema.arguments + message.contextArguments + message.arguments).associateBy { it.name }
            val used = mutableSetOf<String>()
            val occupied = names.keys.toMutableSet()
            val selectAliases = mutableMapOf<String, String>()
            val replacements = mutableListOf<Pair<MessagePattern.Part, String>>()
            var nextAlias = 0
            for (index in 0 until pattern.countParts()) {
                val part = pattern.getPart(index)
                if (part.type != MessagePattern.Part.Type.ARG_START) continue
                val namePart = pattern.getPart(index + 1)
                val icuName = pattern.getSubstring(namePart)
                val name = names.getValue(icuName)
                val root = name.substringBefore('.')
                val argument = arguments[root] ?: throw LocalizationException("Unknown MF1 argument '$name' in '$key'")
                val type = if ('.' in name) {
                    properties[name]?.type ?: throw LocalizationException(
                        "Unknown property path '$name' in '$key'; rebuild to generate its accessor",
                    )
                } else {
                    argument.type
                }
                used += root
                when (part.argType) {
                    MessagePattern.ArgType.SELECT -> {
                        val alias = selectAliases.getOrPut(icuName) {
                            generateSequence { "localizationSelect${nextAlias++}" }.first { occupied.add(it) }
                        }
                        replacements += namePart to alias
                    }
                    MessagePattern.ArgType.PLURAL, MessagePattern.ArgType.SELECTORDINAL, MessagePattern.ArgType.CHOICE -> {
                        require(type.numeric) { "MF1 argument '$name' in '$key' must be numeric" }
                    }
                    MessagePattern.ArgType.SIMPLE -> {
                        val format = pattern.getSubstring(pattern.getPart(index + 2)).lowercase()
                        if (format in setOf("number", "spellout", "ordinal", "duration")) {
                            require(type.numeric) { "MF1 argument '$name' in '$key' must be numeric" }
                        }
                        if (format in setOf("date", "time")) {
                            require(
                                type.temporal,
                            ) { "MF1 argument '$name' in '$key' must be a Date or Instant" }
                        }
                    }
                    else -> Unit
                }
            }
            val missing = message.arguments.filterNot { it.allowUnused }.map { it.name }.filter { it !in used }
            require(missing.isEmpty()) { "Unused function arguments in '$key': ${missing.joinToString()}" }
            selectNames = selectAliases.entries.associate { (original, alias) -> alias to original }
            val formatSource = buildString {
                var cursor = 0
                for ((part, alias) in replacements) {
                    append(parsed.source, cursor, part.index)
                    append(alias)
                    cursor = part.limit
                }
                append(parsed.source, cursor, parsed.source.length)
            }
            formatter = MessageFormat(formatSource, locale.toLocale())
        } catch (e: IllegalArgumentException) {
            throw LocalizationException("Invalid ICU MF1 message '$key' for ${locale.locale}: ${e.message}", e)
        }
    }

    fun format(arguments: Map<String, Any?>): String {
        val resolved = names.mapValues { (_, name) ->
            val value = if ('.' in name) property(name, arguments) else arguments[name]
            when (value) {
                is Enum<*> -> value.name
                is Instant -> Date.from(value)
                null, is String, is Boolean, is Number, is Date -> value
                else -> value.toString()
            }
        }.toMutableMap()
        // ICU short-circuits actual nulls before selecting a branch. Keep other uses unchanged.
        selectNames.forEach { (alias, original) -> resolved[alias] = resolved[original] ?: "null" }
        return formatter.clone().format(resolved)
    }

    private fun property(path: String, arguments: Map<String, Any?>): Any? {
        try {
            val property = properties.getValue(path)
            val read = checkNotNull(property.read) { "Missing generated accessor; rebuild the localization bundle" }
            val value = read(checkNotNull(arguments[path.substringBefore('.')]))
            require(property.type.accepts(value)) { "Property must be ${property.type}" }
            return value
        } catch (e: Exception) {
            throw LocalizationException("Cannot read property '$path' in '$key': ${e.message}", e)
        }
    }
}
