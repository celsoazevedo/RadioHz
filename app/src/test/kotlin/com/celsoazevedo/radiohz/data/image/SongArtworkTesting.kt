package com.celsoazevedo.radiohz.data.image

import kotlin.time.Duration

/** Turns for songs' artwork with no time between them, for tests about something else. */
internal val NO_GAP
    get() = SongArtworkTurns(gap = Duration.ZERO)
