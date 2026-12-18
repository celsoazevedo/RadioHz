package com.celsoazevedo.radiohz.data.model

import java.time.Instant

/**
 * One continuous stretch of listening to one station. [endedAt] is null while the session is in
 * progress ("start - now"). [songCount] counts its tracks, which Clear tracks deletes;
 * [sentSongInfo] says whether the station sent song information at all, so "No song info" shows
 * only when it sent none.
 */
data class Session(
    val id: Long,
    val station: Station,
    val startedAt: Instant,
    val endedAt: Instant?,
    val songCount: Int,
    val sentSongInfo: Boolean,
)

/** One song heard, as Tracks and the session detail list it. */
data class Track(
    val id: Long,
    val playedAt: Instant,
    val song: Song,
    val stationName: String,
)

/**
 * Song information as the station sent it, without the parts at its ends that are the station's own
 * (its name or a web address, docs/data.md, history). [artist] and [title] are set when [text]
 * could be split at its first " - " ("Artist - Title"), and are both null when it could not; then
 * the song is shown, and copied, as [text].
 */
data class Song(
    val text: String,
    val artist: String?,
    val title: String?,
)
