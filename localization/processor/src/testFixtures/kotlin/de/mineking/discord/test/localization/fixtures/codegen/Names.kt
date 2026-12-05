package de.mineking.discord.test.localization.fixtures.codegen

import de.mineking.discord.localization.LocalizationBundle

@LocalizationBundle
interface Names {
    val `object`: String

    fun `when`(`is`: String): String
    fun context(localizationContext: String, kotlin: String): String
    fun mapOf(value: String): String
    fun aliases(localizationMapOf: String, @Suppress("FunctionParameterNaming") localizationMapOf_: String): String
    fun shared(): String
}
