package de.mineking.discord.test.localization.fixtures

import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.localization.LocalizationKey
import java.time.Instant

interface UserArguments {
    val userName: String
}

@LocalizationBundle
interface CounterText : UserArguments {
    val count: Int
    fun title(): String
    fun valueLabel(): String
    fun repeated(): String
    fun confirmRemoval(itemName: String): String

    @LocalizationKey("buttons.increment.label")
    fun incrementLabel(): String
    fun amount(value: Double): String
    fun stamp(at: Instant): String
    fun rank(position: Int): String
    fun address(tone: String): String
    fun enabled(flag: Boolean): String
    fun choice(value: Int): String
    fun quoted(item: String): String
    fun echo(context: String): String
    fun party(): String
}

@LocalizationBundle
interface CommonText {
    fun hello(): String
}

object NestedBundles {
    @LocalizationBundle
    interface Text {
        fun hello(): String
    }
}
