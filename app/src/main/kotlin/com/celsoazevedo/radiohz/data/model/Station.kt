package com.celsoazevedo.radiohz.data.model

import java.time.Instant

/**
 * A station, as stored on the phone: the fields a screen or the player uses. Text has already been
 * checked and capped when it was stored (docs/data.md, untidy data); display rules such as the
 * place and the tags line are applied when it is shown.
 */
data class Station(
    /**
     * The station's key everywhere in the app, a UUID: radio-browser's `stationuuid` for its
     * stations, the phone's own for a saved station (docs/data.md, station IDs).
     */
    val id: String,
    val name: String,
    /** The stream address as entered in the directory; may be a playlist. */
    val url: String,
    /** The address after radio-browser followed redirects and playlists; may be empty or stale. */
    val urlResolved: String,
    /** The station's website, or empty. */
    val homepage: String,
    /** The logo address, or empty when the station has none. */
    val favicon: String,
    /** Comma-separated, lower-case tags, or empty. */
    val tags: String,
    /** ISO 3166-1 alpha-2, upper case, or empty. */
    val countryCode: String,
    /** Free text: a region, a city or anything. Often empty. */
    val state: String,
    /** The format, for example `MP3`, `AAC+`, `UNKNOWN`, or empty. */
    val codec: String,
    /** kbps as the directory gives it; 0 when unknown. */
    val bitrate: Int,
    /** Whether the stream is HLS. */
    val hls: Boolean,
    /** Where the station came from: radio-browser's directory, or saved on the phone. */
    val source: StationSource = StationSource.RadioBrowser,
)

/**
 * Where a station came from (docs/data.md, sources). radio-browser keeps its own stations current;
 * a saved station, one the user added or a copy of an Icecast directory entry, is kept as saved,
 * and nothing about it is sent to radio-browser.
 */
enum class StationSource {
    /** From the radio-browser directory, which keeps it up to date. */
    RadioBrowser,

    /** Added by the user. */
    Own,

    /** A copy of an entry of the Icecast directory, saved when it was played or favourited. */
    Icecast,
}

/**
 * The fields of one of radio-browser's stations that the app does not store, from its full record,
 * fetched once when the station's details page opens and never stored (docs/data.md, stored station
 * fields). Each is checked as the stored fields are; one that is missing or does not pass is null,
 * or empty for text.
 */
data class RadioBrowserDetails(
    /** The languages spoken, as radio-browser names them, comma-separated, or empty. */
    val languages: String,
    /** The votes the station has had. */
    val votes: Int?,
    /** The station's clicks, within the time the server keeps them. */
    val clicks: Int?,
    /** Whether the station's stream passed radio-browser's last check. */
    val lastCheckPassed: Boolean?,
    /** When radio-browser last checked the stream. */
    val lastCheck: Instant?,
    /** When the stream last passed a check. */
    val lastPassedCheck: Instant?,
    /** When the station's details last changed in the directory. */
    val lastChange: Instant?,
    /** Where the station is, in degrees north, when the directory says. */
    val latitude: Double?,
    /** Where the station is, in degrees east, when the directory says. */
    val longitude: Double?,
)
