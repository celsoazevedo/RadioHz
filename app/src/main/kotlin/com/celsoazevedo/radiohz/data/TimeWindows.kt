package com.celsoazevedo.radiohz.data

import java.time.Duration
import java.time.Instant

/**
 * Whether the time from [from] to [to] is inside a window of [length]: from 0 up to [length],
 * [length] itself only when [inclusive]. A negative gap, as when the clock went back or a time came
 * from a phone whose clock was ahead, is never inside (docs/data.md, times). Every window the app
 * keeps, from how long a list stays fresh to the history rules, is checked with this.
 */
internal fun within(
    from: Instant,
    to: Instant,
    length: Duration,
    inclusive: Boolean = false,
): Boolean {
    val gap = Duration.between(from, to)
    return !gap.isNegative && (gap < length || (inclusive && gap == length))
}
