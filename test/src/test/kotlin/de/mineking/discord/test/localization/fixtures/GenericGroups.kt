package de.mineking.discord.test.localization.fixtures

import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.localization.LocalizationMessageGroup

@LocalizationMessageGroup
interface GenericGroup<T> {
    val details: T
    fun description(): String
    fun echo(value: T): String
    fun <R> number(value: R): String
}

interface Labelled {
    val label: String
    val nullableLabel: String?
}

data class LabelBox<T>(override val label: String, val value: T) : Labelled {
    override val nullableLabel: String? = null
}

interface OtherLabel {
    val secondLabel: String
}

@LocalizationMessageGroup
interface MultiBoundGroup<T> where T : Labelled, T : OtherLabel {
    val details: T
    fun description(): String
}

@LocalizationMessageGroup
interface NamedGroup<T : Labelled> {
    val details: T
    fun description(): String
    fun selected(): String
}

@LocalizationBundle
interface GenericText {
    fun <T> group(details: T): GenericGroup<T>
    fun <T> listSize(values: List<T>): String
    fun nullableNumber(value: Int?): String
    fun nullableSelect(value: String?): String
    fun nullableMixed(value: Int?, localizationSelect0: String): String
    fun nullableDate(value: java.time.Instant?): String
    fun nullableNested(value: Int?, details: Labelled): String
    fun <T : Labelled> named(details: T): NamedGroup<T>
    fun <T> multi(details: T): MultiBoundGroup<T> where T : Labelled, T : OtherLabel
    fun <T> boxed(details: LabelBox<T>): NamedGroup<LabelBox<T>>
}
