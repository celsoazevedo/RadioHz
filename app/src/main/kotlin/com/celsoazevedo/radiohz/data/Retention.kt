package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Recording
import java.time.Clock
import java.time.Instant
import java.time.ZonedDateTime

/**
 * The moment before which what is saved is older than this keeps it (docs/data.md, retention): as
 * many calendar months before now on [clock], in its time zone; null for Forever.
 */
fun KeepFor.cutoff(clock: Clock): Instant? = months?.let {
    ZonedDateTime.now(clock).minusMonths(it).toInstant()
}

/**
 * The saved recordings Keep recordings set to [keep] no longer keeps at [clock]'s now: those that
 * started before its cutoff, never the one in progress.
 */
fun List<Recording>.notKept(keep: KeepFor, clock: Clock): List<Recording> {
    val cutoff = keep.cutoff(clock) ?: return emptyList()
    return filter { !it.inProgress && it.startedAt < cutoff }
}
