package de.mineking.discord.test.localization.fixtures

import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.localization.LocalizationMessageGroup
import de.mineking.discord.localization.LocalizationOperation

@LocalizationMessageGroup
interface Block {
    val site: String
    val title: String

    fun heading(): String
    fun description(style: String): String

    @LocalizationOperation
    fun render() = "# ${heading()}\n${description("short")}"

    fun footer(author: String): Footer
}

@LocalizationMessageGroup
interface Footer {
    val title: String
    val author: String
    fun signature(): String

    @LocalizationOperation
    fun render() = "$title — $author: ${signature()}"
}

@LocalizationBundle
interface GroupText {
    val site: String
    fun block(title: String): Block
}
