package com.celsoazevedo.radiohz.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * Every station the app knows, one row per station: the stored fields of docs/data.md, each read by
 * a screen or a rule there. This row is the copy that favourites, sessions, tracks and recordings
 * keep: they refer to it with a foreign key that forbids deleting it while they need it, and a
 * refresh updates it in place (an upsert, never a delete and insert). The name's collation is
 * Android's UNICODE, so the favourites' Name sort puts accented names with their letters, in the
 * order of the process's language (the app's own, or else the phone's). It compares by the language
 * the connection was opened in, so no index may store that order: one written in one language is
 * out of order in another, and SQLite then reports the database corrupt (docs/data.md, schema).
 * [source] is where the station came from, one of [StoredSource]; its index finds the saved
 * stations a search looks through.
 */
@Entity(tableName = "stations", indices = [Index("source")])
data class StationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(collate = ColumnInfo.UNICODE) val name: String,
    val url: String,
    @ColumnInfo(name = "url_resolved") val urlResolved: String,
    val homepage: String,
    val favicon: String,
    val tags: String,
    @ColumnInfo(name = "country_code") val countryCode: String,
    val state: String,
    val codec: String,
    val bitrate: Int,
    val hls: Boolean,
    @ColumnInfo(defaultValue = "'${StoredSource.RADIO_BROWSER}'")
    val source: String = StoredSource.RADIO_BROWSER,
)

/**
 * The values of `stations.source` (docs/data.md, schema), stored as these strings, never as the
 * model's enum names, so that renaming one in the code changes nothing stored.
 */
object StoredSource {
    /** From radio-browser, which keeps the row current. */
    const val RADIO_BROWSER = "radio_browser"

    /** Added by the user, and kept as saved. */
    const val OWN = "own"

    /** A copy of an Icecast directory entry, kept as saved. */
    const val ICECAST = "icecast"
}

/**
 * One cached station list or search result. [key] is the list key as the data layer encodes it.
 * [nextOffset] is the offset of the next page to request, or null when the server has no more; it
 * is kept because stations already in the list are skipped, so the row count is not the offset.
 */
@Entity(tableName = "lists", indices = [Index("key", unique = true)])
data class ListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val key: String,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Instant,
    @ColumnInfo(name = "opened_at") val openedAt: Instant,
    @ColumnInfo(name = "next_offset") val nextOffset: Int?,
)

/**
 * One station in a cached list, at [position]. A station appears once per list, which the unique
 * index enforces. Deleting a list deletes its rows.
 */
@Entity(
    tableName = "list_entries",
    primaryKeys = ["list_id", "position"],
    indices = [Index("list_id", "station_id", unique = true), Index("station_id")],
    foreignKeys =
        [
            ForeignKey(
                entity = ListEntity::class,
                parentColumns = ["id"],
                childColumns = ["list_id"],
                onDelete = ForeignKey.CASCADE,
            ),
            ForeignKey(
                entity = StationEntity::class,
                parentColumns = ["id"],
                childColumns = ["station_id"],
                onDelete = ForeignKey.RESTRICT,
            ),
        ],
)
data class ListEntryEntity(
    @ColumnInfo(name = "list_id") val listId: Long,
    val position: Int,
    @ColumnInfo(name = "station_id") val stationId: String,
)

/**
 * The languages with stations, one per ISO 639 [code]; [name] is radio-browser's name for it with
 * the most stations, used in queries.
 */
@Entity(tableName = "languages")
data class LanguageEntity(@PrimaryKey val code: String, val name: String)

/**
 * The countries with stations, by ISO 3166-1 [code] in upper case, stored in radio-browser's order,
 * most stations first.
 */
@Entity(tableName = "countries") data class CountryEntity(@PrimaryKey val code: String)

/** The radio-browser server names found through DNS. */
@Entity(tableName = "servers") data class ServerEntity(@PrimaryKey val name: String)

/**
 * When each refreshed thing that is not a station list was last done: [name] is `languages`,
 * `countries`, `servers` (found), `favourites` (re-checked) or `icecast` (the Icecast directory's
 * list stored); or `play_reports`, when the reports waiting in [PlayReportEntity] were last made
 * ready.
 */
@Entity(tableName = "refresh_times")
data class RefreshTimeEntity(@PrimaryKey val name: String, val at: Instant)

/**
 * The automatic refreshes in a row that failed, of a thing whose back-off is kept across processes
 * ([name] `icecast`, the Icecast directory's list): how many, and when the last failed
 * (docs/data.md, refreshing).
 */
@Entity(tableName = "refresh_failures")
data class RefreshFailureEntity(
    @PrimaryKey val name: String,
    val failures: Int,
    @ColumnInfo(name = "failed_at") val failedAt: Instant,
)

/**
 * A play of a station to report to radio-browser (docs/data.md, play reports): the station's ID,
 * and whether the report is [ready] for the next batch or waits for the turn that makes it so;
 * neither when nor how often it was played. A station has at most one of each, so that one played
 * again while its report is ready has the next one waiting. It has no foreign key, so it keeps no
 * station's row that nothing else needs.
 */
@Entity(tableName = "play_reports", primaryKeys = ["station_id", "ready"])
data class PlayReportEntity(
    @ColumnInfo(name = "station_id") val stationId: String,
    val ready: Boolean = false,
)
