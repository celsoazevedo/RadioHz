package com.celsoazevedo.radiohz.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * A favourite. [position] is its place in "Your order" (not unique, so places can shift in one
 * update). One index per sort but Name, which sorts by the station's name, which no index may hold
 * (StationEntity).
 */
@Entity(
    tableName = "favourites",
    indices = [Index("position"), Index("added_at"), Index("played_at")],
    foreignKeys =
        [
            ForeignKey(
                entity = StationEntity::class,
                parentColumns = ["id"],
                childColumns = ["station_id"],
                onDelete = ForeignKey.RESTRICT,
            ),
        ],
)
data class FavouriteEntity(
    @PrimaryKey @ColumnInfo(name = "station_id") val stationId: String,
    val position: Int,
    @ColumnInfo(name = "added_at") val addedAt: Instant,
    @ColumnInfo(name = "played_at") val playedAt: Instant?,
)

/**
 * A listening session. [endedAt] is null while it is in progress. [lastHeardAt] is written about
 * once a minute while sound plays, so a session left in progress by a killed app is ended there at
 * the next start. [sentSongInfo] is set once the station sends song information, and stays set
 * after Clear tracks.
 */
@Entity(
    tableName = "sessions",
    indices = [Index("started_at"), Index("station_id", "started_at")],
    foreignKeys =
        [
            ForeignKey(
                entity = StationEntity::class,
                parentColumns = ["id"],
                childColumns = ["station_id"],
                onDelete = ForeignKey.RESTRICT,
            ),
        ],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    @ColumnInfo(name = "station_id") val stationId: String,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "last_heard_at") val lastHeardAt: Instant,
    @ColumnInfo(name = "sent_song_info") val sentSongInfo: Boolean,
)

/**
 * A song heard. It refers to its station directly, so it outlives its session: clearing listening
 * history sets [sessionId] to null. [text] is the song information as the app keeps it (`songOf`):
 * cleaned, without the station's own parts; [artist] and [title] are its parts when it could be
 * split.
 */
@Entity(
    tableName = "tracks",
    indices =
        [
            Index("played_at"),
            Index("station_id", "played_at"),
            Index("session_id", "played_at"),
        ],
    foreignKeys =
        [
            ForeignKey(
                entity = StationEntity::class,
                parentColumns = ["id"],
                childColumns = ["station_id"],
                onDelete = ForeignKey.RESTRICT,
            ),
            ForeignKey(
                entity = SessionEntity::class,
                parentColumns = ["id"],
                childColumns = ["session_id"],
                onDelete = ForeignKey.SET_NULL,
            ),
        ],
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    @ColumnInfo(name = "station_id") val stationId: String,
    @ColumnInfo(name = "session_id") val sessionId: Long?,
    @ColumnInfo(name = "played_at") val playedAt: Instant,
    val text: String,
    val artist: String?,
    val title: String?,
)

/**
 * The recordings index, including the recording in progress. [format] is the file's extension,
 * `mp3`, `aac`, `opus`, `ogg` or `flac`; [uri] is the media store address, or in a chosen folder
 * the document address; [fileName] is the name Android gave the file. [place] is where it was
 * saved, `phone`, `sd_card`, `usb` or `folder`, and [volume] the storage volume it is on, by the
 * media store's name for it. [convertedFrom] is the station's format a converted recording was
 * converted from, `mp3`, `aac`, `aac_plus`, `vorbis`, `opus`, `flac` or `other`, and null for a
 * copy and for a recording made before it was kept (docs/data.md, schema).
 */
@Entity(
    tableName = "recordings",
    indices = [Index("started_at"), Index("station_id")],
    foreignKeys =
        [
            ForeignKey(
                entity = StationEntity::class,
                parentColumns = ["id"],
                childColumns = ["station_id"],
                onDelete = ForeignKey.RESTRICT,
            ),
        ],
)
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    @ColumnInfo(name = "station_id") val stationId: String,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    val format: String,
    val uri: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "in_progress") val inProgress: Boolean,
    val place: String,
    val volume: String,
    @ColumnInfo(name = "converted_from") val convertedFrom: String? = null,
)

/**
 * What the recorder has learned of the station [stationId]'s recordings (docs/data.md, schema):
 * when it was last heard to change its format within one connection ([changedAt]), null for never,
 * so that its recordings are converted from the start for a time after it, and how many times the
 * user was told so ([changeMessages]) and told that a copy cannot hold its format
 * ([conversionMessages]). Keyed by the station's ID alone, with no foreign key: it is kept also
 * once the station's row has gone, and refreshes, the sweep of unused stations and Clear cache
 * never touch it.
 */
@Entity(tableName = "station_conversions")
data class StationConversionEntity(
    @PrimaryKey @ColumnInfo(name = "station_id") val stationId: String,
    @ColumnInfo(name = "changed_at") val changedAt: Instant?,
    @ColumnInfo(name = "change_messages") val changeMessages: Int,
    @ColumnInfo(name = "conversion_messages") val conversionMessages: Int,
)

/**
 * The user's edit of a station from radio-browser or the Icecast directory (docs/data.md, station
 * edits): its own [name], logo ([favicon]) and [homepage], each null where the source's stands. It
 * is kept on this device and never sent. A refresh, the favourites re-check and an update of the
 * Icecast directory's list write `stations` only, so they never change it, and a field not edited
 * follows the source. Every read of a station for display puts each field edited in place of the
 * source's (StationDao.SHOWN). It refers to its station with a foreign key that forbids deleting
 * the station while it is edited, and the sweep of unused stations spares an edited one.
 */
@Entity(
    tableName = "station_edits",
    foreignKeys =
        [
            ForeignKey(
                entity = StationEntity::class,
                parentColumns = ["id"],
                childColumns = ["station_id"],
                onDelete = ForeignKey.RESTRICT,
            ),
        ],
)
data class StationEditEntity(
    @PrimaryKey @ColumnInfo(name = "station_id") val stationId: String,
    val name: String?,
    val favicon: String?,
    val homepage: String?,
)

/**
 * An alarm of the user's (docs/features/alarms.md): the station [stationId] plays at
 * [hour]:[minute] on each of [days], one bit a day from Monday's, the lowest, to Sunday's, or once
 * when it is 0. [snoozeLimit] is null for no limit and [playMinutes] until the user stops it.
 * [snoozedUntil] is when it rings again while it is snoozed, and [snoozes] how often it has been
 * since it rang at its own time. [savedAt] is when the user last saved it or turned it on: a new
 * alarm starts with the choices of the last of them, and one saved while it rings is told by it.
 * Its ID is never given to another alarm, so a late write for one that has gone changes none. It
 * refers to its station with a foreign key that forbids deleting the station while the alarm is
 * there, on or off.
 */
@Entity(
    tableName = "alarms",
    indices = [Index("station_id")],
    foreignKeys =
        [
            ForeignKey(
                entity = StationEntity::class,
                parentColumns = ["id"],
                childColumns = ["station_id"],
                onDelete = ForeignKey.RESTRICT,
            ),
        ],
)
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    @ColumnInfo(name = "station_id") val stationId: String,
    val hour: Int,
    val minute: Int,
    val days: Int,
    @ColumnInfo(name = "is_on") val on: Boolean,
    @ColumnInfo(name = "rise_seconds") val riseSeconds: Int,
    @ColumnInfo(name = "snooze_minutes") val snoozeMinutes: Int,
    @ColumnInfo(name = "snooze_limit") val snoozeLimit: Int?,
    @ColumnInfo(name = "play_minutes") val playMinutes: Int?,
    val vibrate: Boolean,
    @ColumnInfo(name = "snoozed_until") val snoozedUntil: Instant?,
    val snoozes: Int,
    @ColumnInfo(name = "saved_at") val savedAt: Instant,
)
