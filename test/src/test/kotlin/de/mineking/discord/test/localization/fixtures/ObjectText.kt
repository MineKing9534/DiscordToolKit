package de.mineking.discord.test.localization.fixtures

import de.mineking.discord.localization.LocalizationBundle
import net.dv8tion.jda.api.entities.Member
import java.time.Instant

interface NamedProfile {
    val effectiveName: String
}

class Profile : NamedProfile {
    var reads = 0
    var toneReads = 0
    override val effectiveName: String
        get() {
            reads++
            return "Ada"
        }
    val stats = ProfileStats(2, 1.5)
    val registered: Instant = Instant.parse("2000-01-02T12:00:00Z")
    val active = true
    val tone: String
        get() {
            toneReads++
            return "formal"
        }
    val broken: String get() = error("Unavailable name")
}

data class ProfileStats(val count: Int, val amount: Double)

enum class ProfileTone {
    FORMAL,
    ;

    override fun toString(): String = "overridden"
}

class DisplayValue {
    override fun toString(): String = "formal"
}

class DisplayProfile {
    val tone = ProfileTone.FORMAL
    val value = DisplayValue()
}

object DefaultProfile {
    @Suppress("MayBeConstant")
    val name = "Default"
}

@LocalizationBundle
interface ObjectText {
    val actor: Profile

    fun title(): String
    fun repeated(): String
    fun welcome(user: Member): String
    fun identity(user: Member): String
    fun boolean(user: JavaProfile): String
    fun platform(user: JavaProfile): String
    fun acronym(user: JavaProfile): String
    fun nested(user: Profile): String
    fun amount(user: Profile): String
    fun stamp(user: Profile): String
    fun choice(user: Profile): String
    fun select(user: Profile): String
    fun quoted(user: Profile): String
    fun alias(user: Profile, localizationProperty0: String, localizationProperty1: String): String
    fun broken(user: Profile): String
    fun singleton(profile: DefaultProfile): String
    fun objectValue(value: DisplayValue): String
    fun enumValue(value: ProfileTone): String
    fun terminalProperties(profile: DisplayProfile): String
    fun dynamicValue(value: Any?): String
    fun dynamicNumber(value: Any): String
    fun dynamicPlural(value: Any): String
    fun dynamicDate(value: Any): String
}
