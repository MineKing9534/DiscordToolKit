package de.mineking.discord.test.localization.fixtures.menu

import de.mineking.discord.localization.LocalizationBundle

@LocalizationBundle(name = "renamed")
interface NameOverride {
    fun message(): String
}

@LocalizationBundle(`package` = "test.custom")
interface PackageOverride {
    fun message(): String
}

@LocalizationBundle(name = "exact", `package` = "test.elsewhere.deep")
interface BothOverrides {
    fun message(): String
}

@LocalizationBundle(`package` = "test")
interface RootOverride {
    fun message(): String
}
