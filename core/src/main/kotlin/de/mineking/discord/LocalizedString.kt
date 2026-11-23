package de.mineking.discord

import net.dv8tion.jda.api.interactions.DiscordLocale
import java.util.Collections

typealias LocalizedString = LocalizedValue<String>

class LocalizedValue<T>(
    val defaultValue: T,
    translations: Map<DiscordLocale, T> = emptyMap(),
) {
    val translations: Map<DiscordLocale, T> = Collections.unmodifiableMap(LinkedHashMap(translations))

    init {
        require(DiscordLocale.UNKNOWN !in this.translations) { "Localized text cannot use the UNKNOWN locale" }
    }

    operator fun get(locale: DiscordLocale): T = translations[locale] ?: defaultValue

    override fun equals(other: Any?): Boolean = other is LocalizedValue<*> &&
        defaultValue == other.defaultValue && translations == other.translations

    override fun hashCode(): Int = 31 * defaultValue.hashCode() + translations.hashCode()

    override fun toString(): String = "LocalizedValue(defaultValue=$defaultValue, translations=$translations)"
}
