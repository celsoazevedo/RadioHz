package com.celsoazevedo.radiohz.data.image

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

/**
 * The least time between the starts of two requests for songs' artwork. A song lasts minutes, so
 * only a stream that changes the address without end is slowed: whatever it sends, the phone asks
 * for at most one picture, and the document that names it, in this time.
 */
internal val SONG_ARTWORK_GAP = 5.seconds

/**
 * When each request for a song's artwork may go to the network (docs/data.md, song artwork): once
 * it has waited [LOGO_WAIT], as a logo's does, [gap] after the last one started, and only while no
 * newer one waits, so that when a stream sends several addresses together the last, the song on
 * air's, goes first. The first request waits no longer than a logo's.
 *
 * [timeSource] never goes back, as a clock does; a test passes the virtual time it delays in.
 */
internal class SongArtworkTurns(
    private val gap: Duration = SONG_ARTWORK_GAP,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private class Request(val mayStart: TimeMark)

    /** The requests that wait, oldest first. Guarded by this, as [lastStart] is. */
    private val waiting = ArrayList<Request>()
    private var lastStart: TimeMark? = null

    /** Returns when the caller's request may start, which it then counts as doing. */
    suspend fun await() {
        val request = Request(timeSource.markNow() + LOGO_WAIT)
        synchronized(this) { waiting += request }
        try {
            while (true) {
                val left =
                    synchronized(this) {
                        val left =
                            maxOf(
                                -request.mayStart.elapsedNow(),
                                gap - (lastStart?.elapsedNow() ?: gap),
                            )
                        when {
                            left > Duration.ZERO -> left
                            // A newer one goes first: this looks again once it may have.
                            waiting.last() !== request -> LOGO_WAIT
                            else -> {
                                started()
                                return
                            }
                        }
                    }
                delay(left)
            }
        } finally {
            synchronized(this) { waiting -= request }
        }
    }

    /**
     * Counts a request as started now, without a turn of its own: the picture that a document just
     * read names, whose turn was the document's.
     */
    fun started() = synchronized(this) { lastStart = timeSource.markNow() }
}
