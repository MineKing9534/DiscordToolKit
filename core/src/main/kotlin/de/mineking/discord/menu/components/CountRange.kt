package de.mineking.discord.menu.components

/** An integer count range retaining omitted bounds independently of its ClosedRange endpoints. */
class CountRange internal constructor(
    internal val minimum: Int?,
    internal val maximum: Int?,
) : ClosedRange<Int> {
    init {
        require(minimum == null || minimum >= 0) { "Minimum count must be nonnegative" }
        require(maximum == null || maximum >= 0) { "Maximum count must be nonnegative" }
    }

    override val start: Int get() = minimum ?: 0
    override val endInclusive: Int get() = maximum ?: Int.MAX_VALUE

    override fun toString(): String = "${minimum?.toString().orEmpty()}..${maximum?.toString().orEmpty()}"
}

/** Uses the component's capacity as the upper bound, not JDA's default maximum of one. */
fun atLeast(minimum: Int): CountRange = CountRange(minimum, null)

/** Uses the component's minimum as the lower bound: zero, or one for required modal fields. */
fun atMost(maximum: Int): CountRange = CountRange(null, maximum)

/** Uses both component-specific limits. */
fun anyCount(): CountRange = CountRange(null, null)

internal fun ClosedRange<Int>.resolveCountRange(minimum: Int = 0, maximum: Int): IntRange {
    require(minimum >= 0 && maximum >= maxOf(1, minimum)) { "The component has no valid selection capacity" }

    val lower = if (this is CountRange) this.minimum ?: minimum else start
    val upper = if (this is CountRange) this.maximum ?: maximum else endInclusive

    require(lower >= minimum) { "Minimum count $lower is below the component minimum of $minimum" }
    require(upper in 1..maximum) { "Maximum count $upper must be between 1 and $maximum" }
    require(lower <= upper) { "Minimum count $lower exceeds maximum count $upper" }

    return lower..upper
}
