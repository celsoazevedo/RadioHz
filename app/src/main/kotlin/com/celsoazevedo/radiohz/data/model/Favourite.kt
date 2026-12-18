package com.celsoazevedo.radiohz.data.model

import java.time.Instant

/**
 * A station the user saved. [position] is its place in "Your order", from 0; [playedAt] is null
 * until it is first played. Removing a favourite returns it, so Undo can put it back where it was.
 */
data class Favourite(
    val station: Station,
    val position: Int,
    val addedAt: Instant,
    val playedAt: Instant?,
)
