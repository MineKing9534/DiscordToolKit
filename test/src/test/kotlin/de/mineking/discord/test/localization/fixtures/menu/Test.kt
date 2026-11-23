package de.mineking.discord.test.localization.fixtures.menu

import de.mineking.discord.localization.LocalizationBundle

@LocalizationBundle()
interface Test {
    fun message(): String
}

object BundleContainer {
    @LocalizationBundle
    interface Nested {
        fun message(): String
    }
}
