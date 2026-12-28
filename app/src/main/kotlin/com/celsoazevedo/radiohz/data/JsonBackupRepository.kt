package com.celsoazevedo.radiohz.data

import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.api.ApiStation
import com.celsoazevedo.radiohz.data.api.toApiStation
import com.celsoazevedo.radiohz.data.api.toEntity
import com.celsoazevedo.radiohz.data.db.AlarmEntity
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RecordChecks
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.image.MAX_OWN_LOGO_BYTES
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.image.ownLogoFromBackup
import com.celsoazevedo.radiohz.data.validation.FILE_NAME_TIME
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.data.validation.isOwnStationId
import com.celsoazevedo.radiohz.data.validation.webAddress
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import java.time.Instant
import java.time.LocalDateTime
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeToSequence
import okio.ByteString.Companion.decodeHex
import okio.buffer
import okio.source

/**
 * The backup format this version writes, and the newest it reads. Version 2 gave each station its
 * source; a station of version 1 is radio-browser's. Version 3 gave the header the types the file
 * holds ([BackupType]); a file of an older version holds every type it had. Version 4 added the
 * user's edits of stations ([BackupType.StationEdits]), and version 5 the alarms
 * ([BackupType.Alarms]), which no older file holds.
 */
internal const val BACKUP_VERSION = 5

/**
 * The cap on one record of a backup file, enforced while reading: 1 MB, room for a station the user
 * added with the largest logo kept, [MAX_OWN_LOGO_BYTES] in Base64, and its longest texts.
 */
internal const val MAX_BACKUP_RECORD_BYTES = 1024 * 1024

/** The cap on the settings records of one backup file, of which a backup has one. */
internal const val MAX_BACKUP_SETTINGS = 10

/**
 * The cap on the alarms of one backup file: many more than a user makes, and few enough for the
 * Alarms page and the setting of the next alarm, which read them all.
 */
internal const val MAX_BACKUP_ALARMS = 1_000

/**
 * The space the database takes at most, while an import runs, for each byte of the file it imports:
 * an import of 37.6 MB took 2.75 times the file at its peak, its rows in the database and the same
 * pages again in SQLite's log until they were copied in (docs/data.md, import), rounded up.
 */
internal const val DATABASE_BYTES_PER_FILE_BYTE = 3

/** The free space an import leaves, at the least, beside what it is reckoned to need: 32 MB. */
internal const val SPACE_MARGIN = 32L * 1024 * 1024

/** How often the copy of a file checks the free space as it grows: every 16 MB. */
private const val SPACE_CHECK_BYTES = 16L * 1024 * 1024

/** The stored names of the types of a backup, in the header of a file of version 3 and later. */
private val STORED_TYPES =
    mapOf(
        BackupType.Favourites to "favourites",
        BackupType.OwnStations to "own_stations",
        BackupType.StationEdits to "station_edits",
        BackupType.Alarms to "alarms",
        BackupType.History to "history",
        BackupType.Tracks to "tracks",
        BackupType.Settings to "settings",
    )

/**
 * The suggested name of a backup made at [at], local time: `RadioHz_Backup_YYYYMMDD-HHMM.json`
 * (docs/data.md, export). The Export backup page gives it to the system file picker.
 */
fun backupFileName(at: LocalDateTime): String = "RadioHz_Backup_${FILE_NAME_TIME.format(at)}.json"

/**
 * Begins the name of every temporary file an export or import of this process makes, so that
 * [removeTransferLeftovers] tells them from those of a process that ended during a transfer.
 */
private val PROCESS_MARK = UUID.randomUUID().toString()

/**
 * Deletes from [folder], the transfer folder, the temporary files left by processes that ended
 * during an export or import, or with a file read and not imported (docs/data.md, backup). Those of
 * this process are kept.
 */
internal fun removeTransferLeftovers(folder: File) {
    folder.listFiles()?.forEach { if (!it.name.startsWith(PROCESS_MARK)) it.delete() }
}

/**
 * The backup's coverage of the database (docs/data.md, coverage). Every table and column is written
 * by [JsonBackupRepository.export] unless it is listed here; the backup coverage test holds the two
 * together.
 */
internal object BackupCoverage {
    /** Tables (`table`) and columns (`table.column`) left out of the backup, each with why. */
    val leftOut: Map<String, String> =
        mapOf(
            "lists" to "A cache: lists are fetched again when opened",
            "list_entries" to "A cache, with its lists",
            "languages" to "A cache: fetched again when needed",
            "countries" to "A cache: fetched again when needed",
            "servers" to "Found again through DNS",
            "refresh_times" to "When caches were filled, which a new device has not done",
            "refresh_failures" to "Failed updates of a cache, which a new device has not had",
            "recordings" to "Recordings and their index are never in a backup",
            "station_conversions" to
                "What the recorder learned of each station's recordings: learned again",
            "logos" to "Images are never in a backup",
            "icecast_entries" to "The Icecast directory's list: downloaded again when it is on",
            "icecast_search" to "The text index of the Icecast directory's list",
            "alarms.id" to "Rows get new IDs when imported, in the order they had",
            "alarms.snoozed_until" to "A snooze ends within the hour, and is not one to import",
            "alarms.snoozes" to "How often an alarm was snoozed, with the snooze",
            "tracks.id" to "Rows get new IDs when imported",
            "tracks.artist" to "Split again from the text when imported",
            "tracks.title" to "Split again from the text when imported",
        )

    /**
     * Columns written, but given new values when imported: a session's ID, and the link of each of
     * its tracks to it, which import keeps.
     */
    val renumbered: Set<String> = setOf("sessions.id", "tracks.session_id")

    /**
     * Keys of the settings store left out of the backup, each with why (docs/settings.md). The
     * settings record holds every other key ([StoredSettings]); the backup coverage test holds the
     * store's keys to the two.
     */
    val settingsLeftOut: Map<String, String> =
        mapOf(
            "pending_messages" to "The player's messages not yet shown, which are not settings",
            "debug_log" to "The debug log's switch, this device's own choice",
        )
}

/**
 * One record of the backup file. The file is one JSON array of records: the header first, then the
 * settings, the stations, the user's edits of stations, the alarms, the favourites, the sessions
 * and the tracks, so that a record comes after the station and session it refers to. Times are
 * milliseconds since the epoch (UTC).
 */
@Serializable
internal sealed interface BackupRecord {
    /**
     * The file's header: its format [version], and, from version 3, the [types] the file holds by
     * their stored names; with none, it holds every type.
     */
    @Serializable
    @SerialName("radiohz_backup")
    data class Header(val version: Int, val types: List<String>? = null) : BackupRecord

    @Serializable
    @SerialName("settings")
    data class Settings(val settings: StoredSettings) : BackupRecord

    /**
     * A station, with radio-browser's field names, and its [source] as stored (docs/data.md,
     * schema), which version 1 did not have. A station the user added whose logo is an image from
     * the phone has the image itself as [logo], WebP in Base64, and no `favicon`.
     */
    @Serializable
    @SerialName("station")
    data class Station(
        val station: ApiStation,
        val source: String? = null,
        val logo: String? = null,
    ) : BackupRecord

    /**
     * The user's edit of the station with [stationId] (docs/data.md, station edits): each of
     * [name], [favicon] and [homepage] only when edited, an empty [homepage] for none. A logo that
     * is an image from the phone is the image itself, [logo], WebP in Base64, and no [favicon].
     */
    @Serializable
    @SerialName("station_edit")
    data class StationEdit(
        @SerialName("station_id") val stationId: String,
        val name: String? = null,
        val favicon: String? = null,
        val homepage: String? = null,
        val logo: String? = null,
    ) : BackupRecord

    /**
     * An alarm of the user's (docs/data.md, schema): [days] is a bit for each day, Monday's the
     * lowest, and 0 for once; no [snoozeLimit] is no limit, and no [playMinutes] until the user
     * stops it. It keeps whether it is [on], but no snooze.
     */
    @Serializable
    @SerialName("alarm")
    data class Alarm(
        @SerialName("station_id") val stationId: String,
        val hour: Int,
        val minute: Int,
        val days: Int,
        val on: Boolean,
        @SerialName("rise_seconds") val riseSeconds: Int,
        @SerialName("snooze_minutes") val snoozeMinutes: Int,
        @SerialName("snooze_limit") val snoozeLimit: Int? = null,
        @SerialName("play_minutes") val playMinutes: Int? = null,
        val vibrate: Boolean,
        @SerialName("saved_at") val savedAt: Long,
    ) : BackupRecord

    @Serializable
    @SerialName("favourite")
    data class Favourite(
        @SerialName("station_id") val stationId: String,
        val position: Int,
        @SerialName("added_at") val addedAt: Long,
        @SerialName("played_at") val playedAt: Long? = null,
    ) : BackupRecord

    @Serializable
    @SerialName("session")
    data class Session(
        val id: Long,
        @SerialName("station_id") val stationId: String,
        @SerialName("started_at") val startedAt: Long,
        @SerialName("ended_at") val endedAt: Long? = null,
        @SerialName("last_heard_at") val lastHeardAt: Long,
        @SerialName("sent_song_info") val sentSongInfo: Boolean,
    ) : BackupRecord

    @Serializable
    @SerialName("track")
    data class Track(
        @SerialName("station_id") val stationId: String,
        @SerialName("session_id") val sessionId: Long? = null,
        @SerialName("played_at") val playedAt: Long,
        val text: String,
    ) : BackupRecord
}

/**
 * Backup export and import (docs/data.md, backup) over the database and the settings. Recordings
 * and their index are never read or written. [endSessionsInProgress] is history's rule for sessions
 * with no end time; [transferFolder] is the folder of the temporary files of export and import, its
 * own; [freeSpace] is the space free where the copy and the database are kept; [now] is the moment
 * of an import, against which the file's times are checked.
 */
internal class JsonBackupRepository(
    private val database: RadioHzDatabase,
    private val settings: SettingsRepository,
    private val endSessionsInProgress: suspend () -> Unit,
    private val transferFolder: () -> File,
    private val ownLogos: OwnLogos,
    private val freeSpace: () -> Long = { transferFolder().apply { mkdirs() }.usableSpace },
    private val now: () -> Instant = Instant::now,
) : BackupRepository {
    private val dao = database.backupDao()

    private val oneTransfer = OneTransfer()

    /** The copy an import is reading, which forgetting its file leaves to the import to delete. */
    private val importing = AtomicReference<File?>(null)

    override val transfer: StateFlow<Transfer?> = oneTransfer.running

    override val outcomes: StateFlow<List<TransferOutcome>> = oneTransfer.outcomes

    override suspend fun counts(): Map<BackupType, Int> {
        val counts = dao.counts()
        return mapOf(
            BackupType.Favourites to counts.favourites,
            BackupType.OwnStations to counts.ownStations,
            BackupType.StationEdits to counts.stationEdits,
            BackupType.Alarms to counts.alarms,
            BackupType.History to counts.sessions,
            BackupType.Tracks to counts.tracks,
        )
    }

    override suspend fun export(types: Set<BackupType>, open: () -> OutputStream) =
        oneTransfer.export {
            val holds = BackupType.entries.filter { it in types }
            DebugLog.add("backup: Export holds ${holds.joinToString()}")
            writeBackup(types, open)
        }

    override suspend fun read(size: Long?, open: () -> InputStream): ReadResult =
        oneTransfer.read(known = size != null && size > 0) { readFile(size, open) }

    override suspend fun import(file: BackupFile, types: Set<BackupType>): ImportResult =
        oneTransfer.import {
            // What kinds, and how many of each: never what they hold.
            val takes =
                file.holds.filterKeys { it in types }.map { (type, count) -> "$type $count" }
            DebugLog.add("backup: Import takes ${takes.joinToString()}")
            importFile(file, types)
        }

    override fun forget(file: BackupFile) {
        if (importing.get() != file.copy) file.copy.delete()
    }

    override fun outcomeShown(outcome: TransferOutcome) = oneTransfer.shown(outcome)

    private suspend fun writeBackup(types: Set<BackupType>, open: () -> OutputStream) {
        val stored = settings.settings.first().toStored()
        withContext(Dispatchers.IO) {
            // Made whole in a temporary file of the app's own, then copied: every Room transaction,
            // a reading one too, runs one at a time, so the transaction must end before the file
            // picker's provider, perhaps a slow cloud one, has to take a byte, or the player's
            // history writes wait for it.
            val made = temporaryFile()
            try {
                made.bufferedWriter().use { writer -> writeRecords(writer, stored, types) }
                open().use { to ->
                    made.inputStream().use { it.copyTo(to) }
                    to.flush()
                }
            } finally {
                made.delete()
            }
        }
    }

    /** A new temporary file in the transfer folder, named with this process's mark. */
    private fun temporaryFile(): File =
        File.createTempFile(PROCESS_MARK, ".json", transferFolder().apply { mkdirs() })

    /**
     * Writes the records of [types] to [writer], with [stored] as the settings, history in one
     * transaction, with its progress: the records written of those counted in that transaction. The
     * stations written are those the records written refer to, as their sources have them, and the
     * stations the user added when [types] holds them. A track keeps its session only when the
     * listening history goes too.
     */
    private suspend fun writeRecords(
        writer: Writer,
        stored: StoredSettings,
        types: Set<BackupType>,
    ) {
        var written = 0L
        var records = 0L
        fun write(record: BackupRecord) {
            writer.write(if (written == 0L) "[\n" else ",\n")
            writer.write(JSON.encodeToString(BackupRecord.serializer(), record))
            oneTransfer.progress(++written, records)
        }
        val own = BackupType.OwnStations in types
        val favourites = BackupType.Favourites in types
        val history = BackupType.History in types
        val tracks = BackupType.Tracks in types
        val edits = BackupType.StationEdits in types
        val alarms = BackupType.Alarms in types
        write(
            BackupRecord.Header(
                BACKUP_VERSION,
                BackupType.entries.filter { it in types }.map(STORED_TYPES::getValue),
            ),
        )
        if (BackupType.Settings in types) write(BackupRecord.Settings(stored))
        // One transaction, so the file is one moment's history even while the player writes.
        database.withTransaction {
            val counts = dao.counts()
            records =
                written +
                    dao.stationCount(own, favourites, history, tracks, edits, alarms) +
                    (if (edits) counts.stationEdits else 0) +
                    (if (alarms) counts.alarms else 0) +
                    (if (favourites) counts.favourites else 0) +
                    (if (history) counts.sessions else 0) +
                    (if (tracks) counts.tracks else 0)
            forEachRow(
                { after, limit ->
                    dao.stations(after, limit, own, favourites, history, tracks, edits, alarms)
                },
                { it.id },
                "",
            ) {
                // A logo from the phone goes with the stations the user added; a station of theirs
                // that is only referred to goes without it.
                val logo = if (own) ownLogos.read(it.favicon) else null
                val station = it.toApiStation()
                when {
                    logo != null -> {
                        val base64 = Base64.getEncoder().encodeToString(logo)
                        write(BackupRecord.Station(station.copy(favicon = ""), it.source, base64))
                    }
                    isOwnLogo(it.favicon) ->
                        write(BackupRecord.Station(station.copy(favicon = ""), it.source))
                    else -> write(BackupRecord.Station(station, it.source))
                }
            }
            if (edits) {
                forEachRow(dao::stationEdits, { it.stationId }, "") {
                    // A logo from the phone goes as the image itself, as a station's does.
                    val logo = it.favicon?.let { favicon -> ownLogos.read(favicon) }
                    val favicon = it.favicon?.takeUnless(::isOwnLogo)
                    write(
                        BackupRecord.StationEdit(
                            it.stationId,
                            it.name,
                            favicon,
                            it.homepage,
                            logo?.let(Base64.getEncoder()::encodeToString),
                        ),
                    )
                }
            }
            if (alarms) {
                for (alarm in dao.alarms()) {
                    write(
                        BackupRecord.Alarm(
                            alarm.stationId,
                            alarm.hour,
                            alarm.minute,
                            alarm.days,
                            alarm.on,
                            alarm.riseSeconds,
                            alarm.snoozeMinutes,
                            alarm.snoozeLimit,
                            alarm.playMinutes,
                            alarm.vibrate,
                            alarm.savedAt.toEpochMilli(),
                        ),
                    )
                }
            }
            if (favourites) {
                forEachRow(
                    { after, limit -> dao.favourites(after.first, after.second, limit) },
                    { it.position to it.stationId },
                    Int.MIN_VALUE to "",
                ) {
                    write(
                        BackupRecord.Favourite(
                            it.stationId,
                            it.position,
                            it.addedAt.toEpochMilli(),
                            it.playedAt?.toEpochMilli(),
                        ),
                    )
                }
            }
            if (history) {
                forEachRow(dao::sessions, { it.id }, 0L) {
                    write(
                        BackupRecord.Session(
                            it.id,
                            it.stationId,
                            it.startedAt.toEpochMilli(),
                            it.endedAt?.toEpochMilli(),
                            it.lastHeardAt.toEpochMilli(),
                            it.sentSongInfo,
                        ),
                    )
                }
            }
            if (tracks) {
                forEachRow(dao::tracks, { it.id }, 0L) {
                    write(
                        BackupRecord.Track(
                            it.stationId,
                            it.sessionId.takeIf { history },
                            it.playedAt.toEpochMilli(),
                            it.text,
                        ),
                    )
                }
            }
        }
        writer.write("\n]\n")
        DebugLog.add("backup: ${counted(written, "record", "records")} written")
    }

    /**
     * Whether the space free leaves room, with the margin, for the database to take in a file of
     * [bytes], and, when [andTheCopy], for the copy of it too.
     */
    private fun roomFor(bytes: Long, andTheCopy: Boolean): Boolean =
        freeSpace() >=
            (if (andTheCopy) bytes else 0) + DATABASE_BYTES_PER_FILE_BYTE * bytes + SPACE_MARGIN

    /**
     * Reads the file [open] opens: copies it whole to a temporary file, then reads the copy
     * through, to tell whether it is a backup and what it holds. The copy is kept, for the import,
     * when it is; otherwise it is deleted. Its progress is the share of the reading done, when the
     * file's [size] is known: the copy reads it once and the check reads the copy again, each half.
     */
    private suspend fun readFile(size: Long?, open: () -> InputStream): ReadResult =
        withContext(Dispatchers.IO) {
            if (size != null && size > 0 && !roomFor(size, andTheCopy = true)) {
                return@withContext ReadResult.Refused(ImportResult.NotEnoughSpace)
            }
            val copy = temporaryFile()
            var kept = false
            try {
                val read = copy(open, copy, size) ?: readThrough(copy, size)
                kept = read is ReadResult.Read
                read
            } finally {
                if (!kept) copy.delete()
            }
        }

    /**
     * Copies the file [open] opens to [copy], counting the bytes of each record against the record
     * cap, outside any transaction, so that a provider that stalls holds up none of the database's
     * writes. Gives null once the file is copied whole, or its refusal: a file that cannot be
     * opened or read to its end, one with a record over its cap, or one the free space would not
     * take, checked as the copy grows, so that a file of no size given, or an endless one, stops
     * before the disk is full. A copy that cannot be written is the app's failure, and is thrown.
     */
    private suspend fun copy(
        open: () -> InputStream,
        copy: File,
        size: Long?,
    ): ReadResult.Refused? {
        val from =
            try {
                open()
            } catch (_: Exception) {
                return ReadResult.Refused(ImportResult.Unreadable)
            }
        RecordCap(from, MAX_BACKUP_RECORD_BYTES).use { file ->
            copy.outputStream().use { to ->
                val buffer = ByteArray(COPY_BUFFER)
                var copied = 0L
                var checked = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read =
                        try {
                            file.read(buffer)
                        } catch (_: TooLargeException) {
                            return ReadResult.Refused(ImportResult.TooLarge)
                        } catch (_: IOException) {
                            return ReadResult.Refused(ImportResult.Unreadable)
                        }
                    if (read < 0) break
                    copied += read
                    if (copied - checked >= SPACE_CHECK_BYTES) {
                        checked = copied
                        if (!roomFor(copied, andTheCopy = false)) {
                            return ReadResult.Refused(ImportResult.NotEnoughSpace)
                        }
                    }
                    to.write(buffer, 0, read)
                    if (size != null && size > 0) {
                        oneTransfer.progress(minOf(copied, size), 2 * size)
                    }
                }
            }
        }
        return null
    }

    /**
     * Reads [copy], the file copied whole, through, as an import would, without changing anything:
     * a file that is not a backup, comes from a newer version, or has more settings records or
     * alarms than their cap, is refused. Gives the types it holds, each with how many records of it
     * the file has. Its progress is the second half of the share of [size], or of the copy's size.
     */
    private suspend fun readThrough(copy: File, size: Long?): ReadResult {
        val length = copy.length()
        if (!roomFor(length, andTheCopy = false)) {
            return ReadResult.Refused(ImportResult.NotEnoughSpace)
        }
        val total = size?.takeIf { it > 0 } ?: length
        val progress = { read: Long ->
            oneTransfer.progress(total + read * total / length.coerceAtLeast(1), 2 * total)
        }
        return readCopy(copy, progress, { ReadResult.Refused(it) }) { header, records ->
            val counts = mutableMapOf<BackupType, Int>()
            var settingsRecords = 0
            for (record in records) {
                currentCoroutineContext().ensureActive()
                val type =
                    when (record) {
                        // A second header is refused as it is read.
                        is BackupRecord.Header -> null
                        is BackupRecord.Settings -> {
                            checkCount(++settingsRecords, MAX_BACKUP_SETTINGS)
                            BackupType.Settings
                        }
                        is BackupRecord.Station ->
                            BackupType.OwnStations.takeIf {
                                sourceOf(record, header.version) == StoredSource.OWN
                            }
                        is BackupRecord.StationEdit -> BackupType.StationEdits
                        is BackupRecord.Alarm -> {
                            checkCount((counts[BackupType.Alarms] ?: 0) + 1, MAX_BACKUP_ALARMS)
                            BackupType.Alarms
                        }
                        is BackupRecord.Favourite -> BackupType.Favourites
                        is BackupRecord.Session -> BackupType.History
                        is BackupRecord.Track -> BackupType.Tracks
                    }
                if (type != null) counts[type] = (counts[type] ?: 0) + 1
            }
            ReadResult.Read(BackupFile(typesOf(header).associateWith { counts[it] ?: 0 }, copy))
        }
    }

    /**
     * Imports [types] of [file], those it holds, from its copy, which it deletes however it ends,
     * once it has checked that the space free takes it; then the file's settings, when they are
     * imported.
     */
    private suspend fun importFile(file: BackupFile, types: Set<BackupType>): ImportResult {
        val copy = file.copy
        importing.set(copy)
        try {
            val chosen = types intersect file.holds.keys
            val outcome =
                withContext(Dispatchers.IO) {
                    if (roomFor(copy.length(), andTheCopy = false)) importCopy(copy, chosen)
                    else Refused(ImportResult.NotEnoughSpace)
                }
            if (outcome is Imported && BackupType.Settings in chosen) {
                // DataStore cannot join the database's transaction, so the settings follow it at
                // once. Outside the checks of the file: a failure here is not a bad file. Keep
                // recordings is never made shorter, which would delete recordings at the next
                // start.
                val replacement = outcome.settings.toSettings(wallpaperAvailable = true)
                settings.update {
                    replacement.copy(
                        keepRecordings =
                            maxOf(
                                it.keepRecordings,
                                replacement.keepRecordings,
                                compareBy { keep -> keep.months ?: Long.MAX_VALUE },
                            ),
                    )
                }
            }
            return outcome.result
        } finally {
            importing.set(null)
            copy.delete()
        }
    }

    /**
     * Imports [types] from [copy], the file copied whole and checked, with its progress: the share
     * of the copy read. A failure to read the copy or to keep a logo is the app's, and is thrown.
     */
    private suspend fun importCopy(copy: File, types: Set<BackupType>): Outcome {
        val length = copy.length()
        val progress = { read: Long -> oneTransfer.progress(read, length) }
        return readCopy(copy, progress, ::Refused) { header, records ->
            importRecords(header, records, types)
        }
    }

    /**
     * Reads [copy], the file copied whole, as a backup, giving [progress] the bytes read so far:
     * skips one UTF-8 byte-order mark at its start, which some editors write, and gives [read] the
     * file's header and the records after it, which refuse a second header as it is read. A file
     * that is not a backup, comes from a newer version or has a record over its cap gives [refused]
     * the reason.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private inline fun <T> readCopy(
        copy: File,
        noinline progress: (read: Long) -> Unit,
        refused: (ImportResult) -> T,
        read: (BackupRecord.Header, Sequence<BackupRecord>) -> T,
    ): T =
        try {
            copy.source().buffer().use { source ->
                if (source.rangeEquals(0, UTF8_BOM)) source.skip(UTF8_BOM.size.toLong())
                val records =
                    JSON.decodeToSequence(
                            Counted(source.inputStream(), progress),
                            BackupRecord.serializer(),
                            DecodeSequenceMode.ARRAY_WRAPPED,
                        )
                        .iterator()
                val first = if (records.hasNext()) records.next() else null
                val refusal = refusalOf(first)
                if (refusal != null) {
                    refused(refusal)
                } else {
                    val rest =
                        records.asSequence().onEach {
                            if (it is BackupRecord.Header) {
                                throw IllegalArgumentException("A second header")
                            }
                        }
                    read(first as BackupRecord.Header, rest)
                }
            }
        } catch (_: TooLargeException) {
            refused(ImportResult.TooLarge)
        } catch (_: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException is an IllegalArgumentException.
            refused(ImportResult.NotABackup)
        }

    /**
     * Why a file whose first record is [record] is refused, or null when that is its header: not a
     * backup, or one from a newer version.
     */
    private fun refusalOf(record: BackupRecord?): ImportResult? =
        when {
            record !is BackupRecord.Header || record.version < 1 -> ImportResult.NotABackup
            record.version > BACKUP_VERSION -> ImportResult.NewerVersion
            else -> null
        }

    /** What reading the file gave: a refusal, or history imported and the settings to apply. */
    private sealed class Outcome(val result: ImportResult)

    private class Refused(result: ImportResult) : Outcome(result)

    private class Imported(val settings: StoredSettings) : Outcome(ImportResult.Imported)

    /**
     * Imports [types] from the file whose [header] is read and whose [records] follow it, in one
     * transaction: those of favourites, alarms, history, tracks replace the phone's, and the
     * stations the user added are added to the phone's. A failure keeps none of the file, and none
     * of the logos its stations brought.
     */
    private suspend fun importRecords(
        header: BackupRecord.Header,
        records: Sequence<BackupRecord>,
        types: Set<BackupType>,
    ): Outcome {
        val writer = ImportWriter(database, ownLogos, header.version, RecordChecks(now()), types)
        try {
            database.withTransaction {
                writer.deleteReplaced()
                for (record in records) writer.write(record)
                writer.finish()
                if (BackupType.History in types) endSessionsInProgress()
                writer.deleteUnusedStations()
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) { writer.removeLogos() }
            throw e
        }
        // The logos of the stations the user added that nothing imported referred to.
        writer.removeLogos()
        return Imported(writer.settings)
    }

    /**
     * Gives [action] every row of a table in key order, read in pages of [PAGE] rows from after
     * [start], so that no more than a page is held at once.
     */
    private suspend fun <Row, Key> forEachRow(
        read: suspend (after: Key, limit: Int) -> List<Row>,
        key: (Row) -> Key,
        start: Key,
        action: suspend (Row) -> Unit,
    ) {
        var after = start
        while (true) {
            val page = read(after, PAGE)
            for (row in page) action(row)
            if (page.size < PAGE) break
            after = key(page.last())
        }
    }

    private companion object {
        const val PAGE = 500

        /** How many bytes the copy of an imported file reads and writes at a time. */
        const val COPY_BUFFER = 64 * 1024

        /** The UTF-8 byte-order mark. */
        val UTF8_BOM = "efbbbf".decodeHex()

        val JSON = Json { ignoreUnknownKeys = true }
    }
}

/**
 * The types the file with [header] holds: those it lists, or, with no list, as in versions 1 and 2,
 * every type but the user's edits of stations and the alarms, which came in versions 4 and 5.
 */
private fun typesOf(header: BackupRecord.Header): Set<BackupType> =
    header.types
        ?.mapNotNull { stored -> STORED_TYPES.entries.firstOrNull { it.value == stored }?.key }
        ?.toSet() ?: (BackupType.entries.toSet() - BackupType.StationEdits - BackupType.Alarms)

/**
 * The source of a station [record] of a file of [version]: radio-browser's for version 1, which had
 * none; from version 2, a station without its source makes the file not a backup.
 */
private fun sourceOf(record: BackupRecord.Station, version: Int): String =
    if (version == 1) StoredSource.RADIO_BROWSER
    else requireNotNull(record.source) { "A station without its source" }

/** Fails the import as too large when [count] records of one kind pass their cap, [max]. */
private fun checkCount(count: Int, max: Int) {
    if (count > max) throw TooLargeException(max.toLong())
}

/** Passes on the bytes of [input], telling [onRead] after each read how many it has passed on. */
private class Counted(private val input: InputStream, private val onRead: (Long) -> Unit) :
    InputStream() {
    private var count = 0L

    override fun read(): Int = input.read().also { if (it >= 0) onRead(++count) }

    override fun read(b: ByteArray, off: Int, len: Int): Int =
        input.read(b, off, len).also {
            if (it > 0) {
                count += it
                onRead(count)
            }
        }

    override fun close() = input.close()
}

/**
 * Passes on the bytes of a backup file, and fails with [TooLargeException] as soon as one record, a
 * value of the file's top-level array, holds more than [limit] bytes. The JSON reader holds a whole
 * string, a whole skipped value, or, when `type` is not a record's first key, the whole record in
 * memory, so this bounds what one record can make it hold. It follows only strings and nesting,
 * enough to tell where each record starts and ends; the reader checks the rest. White space outside
 * strings is not counted: the reader skips it without holding it.
 */
private class RecordCap(private val input: InputStream, private val limit: Int) : InputStream() {
    private var depth = 0
    private var inString = false
    private var escaped = false
    private var recordBytes = 0

    override fun read(): Int = input.read().also { if (it >= 0) see(it) }

    override fun read(b: ByteArray, off: Int, len: Int): Int =
        input.read(b, off, len).also { count ->
            for (i in off until off + count) see(b[i].toInt() and 0xFF)
        }

    override fun close() = input.close()

    private fun see(byte: Int) {
        if (inString) {
            when {
                escaped -> escaped = false
                byte == '\\'.code -> escaped = true
                byte == '"'.code -> inString = false
            }
        } else {
            when (byte) {
                '"'.code -> inString = true
                '{'.code,
                '['.code -> depth++
                '}'.code,
                ']'.code -> depth--
                ','.code ->
                    if (depth == 1) {
                        recordBytes = 0
                        return
                    }
                ' '.code,
                '\t'.code,
                '\n'.code,
                '\r'.code -> return
            }
        }
        if (depth >= 1 && ++recordBytes > limit) throw TooLargeException(limit.toLong())
    }
}

/** How many rows import writes in one database call. */
private const val BATCH = 500

/**
 * Writes imported records of [types], inside the import's transaction, and keeps the file's
 * [settings]. Favourites, history, tracks, alarms and the user's edits of stations of the file take
 * the place of the phone's; the stations the user added are added to the phone's. A record of a
 * type not imported is passed over. Every station ID, address and text goes through the same checks
 * as data from the network; a record that fails them, refers to a station or session not imported
 * before it, is dated before the epoch or more than a day after the import ([RecordChecks], as the
 * rescue of a damaged database checks), is a session that ends or was last heard before it started,
 * is a session whose ID an imported one has, is a station whose source is not one the app knows, or
 * is a station the user added whose ID is not of the form the app gives those, is refused alone. A
 * station the user added comes as one of theirs when they are imported; otherwise the phone's own
 * row of it stands for it, and with none it comes only once an imported record refers to it. A
 * track keeps the session it names only when it was heard on that session's station within its
 * time. A station of a file of [version] 1 is radio-browser's; from version 2 a station without its
 * source makes the file not a backup. More settings records or alarms than their cap make the file
 * too large.
 *
 * Rows are written [BATCH] at a time: a database call for each of 100,000 tracks took most of a
 * minute on a phone. What waits is written whenever a record of another kind comes, which may refer
 * to it or need its row, and at the end ([finish]).
 */
private class ImportWriter(
    private val database: RadioHzDatabase,
    private val ownLogos: OwnLogos,
    private val version: Int,
    private val checks: RecordChecks,
    private val types: Set<BackupType>,
) {
    private val dao = database.backupDao()

    /**
     * The IDs of the file's stations that passed the checks, each the value of its own key, so that
     * the sessions of a station hold one copy of its ID; other records may refer to them.
     */
    private val stations = HashMap<String, String>()

    /** Those of [stations] the phone did not have, which this import added. */
    private val added = mutableListOf<String>()

    /** The stations whose edits this import wrote, by ID. */
    private val edited = HashSet<String>()

    /** Each session imported, by its ID in the file. */
    private val sessions = HashMap<Long, ImportedSession>()

    /**
     * The file's stations the user added that the phone does not have, while they are not imported
     * and nothing imported has referred to them, by ID ([referTo]).
     */
    private val unreferred = HashMap<String, StationEntity>()

    /**
     * The logos this import kept, which a failure, or a station of [unreferred] left there, leaves
     * no station naming ([removeLogos]).
     */
    private val storedLogos = mutableListOf<String>()

    /** The file's settings: those of its last settings record, or the defaults with none. */
    var settings = StoredSettings()
        private set

    private var settingsRecords = 0
    private var alarms = 0
    private var lastStation: StationEntity? = null

    /** The rows checked and not yet written, all of one kind, that of the last record. */
    private val waitingStations = mutableListOf<StationEntity>()
    private val waitingFavourites = mutableListOf<FavouriteEntity>()

    /** Sessions checked and not yet written, by their ID in the file. */
    private val waitingSessions = LinkedHashMap<Long, SessionEntity>()
    private val waitingTracks = mutableListOf<TrackEntity>()
    private var waiting = 0
    private var lastKind: KClass<out BackupRecord>? = null

    /**
     * The `favicon` naming [base64], a station's logo from the phone in the file, once checked as a
     * download is, made small and kept; null, so that the station has no logo, when it is refused.
     * Throws when it cannot be kept, as on a full disk: a failure of the app's, not of the file.
     */
    private suspend fun ownLogo(base64: String): String? {
        val webp =
            try {
                ownLogoFromBackup(Base64.getDecoder().decode(base64))
            } catch (_: IllegalArgumentException) {
                return null
            } catch (_: IOException) {
                return null
            }
        return ownLogos.store(webp).also { storedLogos += it }
    }

    /**
     * Deletes the logos this import kept that no station the user added and no edit names: those of
     * [unreferred] and of edits refused, or all after a failure, whose transaction kept none of the
     * file's stations. One that cannot be deleted, or a database that cannot be read, leaves them
     * for the next start.
     */
    suspend fun removeLogos() {
        if (storedLogos.isEmpty()) return
        try {
            val used = database.stationDao().keptFavicons().toSet()
            ownLogos.delete(storedLogos.filterNot { it in used })
        } catch (_: Exception) {
            // Removed at the next start, with every logo no station names.
        }
    }

    /**
     * Deletes the phone's records of the types imported that the file's replace: tracks, sessions,
     * favourites, alarms and the user's edits of stations. Sessions deleted while the tracks stay
     * leave those tracks without a session, as the database's link from a track to its session
     * clears.
     */
    suspend fun deleteReplaced() {
        if (BackupType.Tracks in types) database.historyDao().deleteTracks()
        if (BackupType.History in types) database.historyDao().deleteSessions()
        if (BackupType.Favourites in types) dao.deleteFavourites()
        if (BackupType.StationEdits in types) dao.deleteStationEdits()
        if (BackupType.Alarms in types) dao.deleteAlarms()
    }

    suspend fun write(record: BackupRecord) {
        if (record::class != lastKind) {
            writeWaiting()
            lastKind = record::class
        }
        when (record) {
            is BackupRecord.Station -> {
                val source = sourceOf(record, version)
                if (stationSourceOrNull(source) == null) return
                val checked = record.station.toEntity()?.copy(source = source) ?: return
                // Any other ID may be another source's station, which a row of the user's hides.
                if (source == StoredSource.OWN && !isOwnStationId(checked.id)) return
                // Of a station given twice, the first is kept.
                if (checked.id in stations || checked.id in unreferred) return
                // A station the phone already has keeps its row, which may be newer, and its logo.
                val newOwn =
                    source == StoredSource.OWN &&
                        database.stationDao().stationEntity(checked.id) == null
                val logo = record.logo
                val station =
                    if (logo == null || !newOwn) {
                        checked
                    } else {
                        ownLogo(logo)?.let { checked.copy(favicon = it) } ?: checked
                    }
                if (newOwn && BackupType.OwnStations !in types) {
                    // Not imported, so added only for an imported record that refers to it.
                    unreferred[station.id] = station
                    return
                }
                waitingStations += station
                stations[station.id] = station.id
            }
            is BackupRecord.StationEdit -> {
                editStation(record)
                return
            }
            is BackupRecord.Alarm -> {
                checkCount(++alarms, MAX_BACKUP_ALARMS)
                addAlarm(record)
                return
            }
            is BackupRecord.Favourite -> {
                if (BackupType.Favourites !in types) return
                if (!checks.dated(record.addedAt, record.playedAt)) return
                val station = referTo(record.stationId) ?: return
                waitingFavourites +=
                    FavouriteEntity(
                        station,
                        record.position,
                        Instant.ofEpochMilli(record.addedAt),
                        record.playedAt?.let(Instant::ofEpochMilli),
                    )
            }
            is BackupRecord.Session -> {
                if (BackupType.History !in types) return
                // As with a station or favourite given twice, the first one imported wins.
                if (record.id in sessions) return
                if (!checks.session(record.startedAt, record.endedAt, record.lastHeardAt)) return
                val station = referTo(record.stationId) ?: return
                sessions[record.id] =
                    ImportedSession(
                        station,
                        record.startedAt,
                        maxOf(record.endedAt ?: 0, record.lastHeardAt),
                    )
                waitingSessions[record.id] =
                    SessionEntity(
                        0,
                        station,
                        Instant.ofEpochMilli(record.startedAt),
                        record.endedAt?.let(Instant::ofEpochMilli),
                        Instant.ofEpochMilli(record.lastHeardAt),
                        record.sentSongInfo,
                    )
            }
            is BackupRecord.Track -> {
                if (BackupType.Tracks !in types) return
                if (!checks.dated(record.playedAt)) return
                val row =
                    unreferred[record.stationId]
                        ?: stations[record.stationId]?.let { stationRow(it) }
                        ?: return
                val song = songOf(record.text, row.name, row.homepage) ?: return
                referTo(row.id)
                // Without the history imported, no session of the file is there to keep.
                val session =
                    record.sessionId?.let(sessions::get)?.takeIf {
                        it.station == record.stationId && it.holds(record.playedAt)
                    }
                waitingTracks +=
                    TrackEntity(
                        0,
                        record.stationId,
                        session?.id,
                        Instant.ofEpochMilli(record.playedAt),
                        song.text,
                        song.artist,
                        song.title,
                    )
            }
            is BackupRecord.Settings -> {
                checkCount(++settingsRecords, MAX_BACKUP_SETTINGS)
                settings = record.settings
                return
            }
            is BackupRecord.Header -> return
        }
        if (++waiting >= BATCH) writeWaiting()
    }

    /**
     * Writes [record], the user's edit of a station imported before it, as one made on the phone is
     * ([editOf]), when the edits are imported: an edit of a station the user added, of a station
     * not imported, or of one edited before in the file, is refused alone. Its logo from the phone
     * is checked and kept as a station's is ([ownLogo]); one refused leaves the station's logo as
     * its source has it. Edits are few, made by hand, so each is written as it comes.
     */
    private suspend fun editStation(record: BackupRecord.StationEdit) {
        if (BackupType.StationEdits !in types) return
        val id = stations[record.stationId] ?: return
        if (id in edited) return
        val station = stationRow(id)
        if (station.source == StoredSource.OWN) return
        val favicon = record.logo?.let { ownLogo(it) } ?: record.favicon?.let(::webAddress)
        val edit = editOf(station, record.name, favicon, record.homepage) ?: return
        dao.insertStationEdit(edit)
        edited += id
    }

    /**
     * Writes [record], an alarm of a station imported before it, when the alarms are imported, once
     * checked as the rescue of a damaged database checks one ([RecordChecks.alarm]): on or off as
     * it was, with no snooze. Alarms are few, made by hand, so each is written as it comes.
     */
    private suspend fun addAlarm(record: BackupRecord.Alarm) {
        if (BackupType.Alarms !in types) return
        val alarm =
            checks.alarm(
                AlarmEntity(
                    0,
                    record.stationId,
                    record.hour,
                    record.minute,
                    record.days,
                    record.on,
                    record.riseSeconds,
                    record.snoozeMinutes,
                    record.snoozeLimit,
                    record.playMinutes,
                    record.vibrate,
                    snoozedUntil = null,
                    snoozes = 0,
                    savedAt = Instant.ofEpochMilli(record.savedAt),
                ),
            ) ?: return
        if (referTo(record.stationId) != null) dao.insertAlarm(alarm)
    }

    /**
     * Writes the rows waiting, stations first, then favourites, sessions and tracks, so that each
     * comes after what it refers to.
     */
    private suspend fun writeWaiting() {
        if (waitingStations.isNotEmpty()) {
            dao.insertStations(waitingStations).forEachIndexed { i, row ->
                if (row != -1L) added += waitingStations[i].id
            }
            waitingStations.clear()
        }
        if (waitingFavourites.isNotEmpty()) {
            dao.insertFavourites(waitingFavourites)
            waitingFavourites.clear()
        }
        if (waitingSessions.isNotEmpty()) {
            val ids = dao.insertSessions(waitingSessions.values.toList())
            waitingSessions.keys.forEachIndexed { i, id -> sessions.getValue(id).id = ids[i] }
            waitingSessions.clear()
        }
        if (waitingTracks.isNotEmpty()) {
            dao.insertTracks(waitingTracks)
            waitingTracks.clear()
        }
        waiting = 0
    }

    /**
     * The ID of the station with [id], as [stations] holds it, for an imported record to refer to;
     * null when the file gives no such station that passed the checks. One of [unreferred] is added
     * first, as one of the user's.
     */
    private suspend fun referTo(id: String): String? {
        stations[id]?.let {
            return it
        }
        val station = unreferred.remove(id) ?: return null
        if (dao.insertStations(listOf(station)).single() != -1L) added += station.id
        stations[station.id] = station.id
        return station.id
    }

    /**
     * The phone's row of the station with [id], as its source has it, which an imported station
     * record has given or the phone had already: a track's song is built for the station as its
     * stream names it, and an edit compared with it. The last row read is kept, since a file's
     * tracks come in the order they were heard, mostly several in a row from one station.
     */
    private suspend fun stationRow(id: String): StationEntity =
        lastStation?.takeIf { it.id == id }
            ?: checkNotNull(database.stationDao().stationEntity(id)).also { lastStation = it }

    /**
     * Writes the rows waiting, then, with the favourites imported, makes "Your order" dense again,
     * whatever positions it had.
     */
    suspend fun finish() {
        writeWaiting()
        if (BackupType.Favourites !in types) return
        val favourites = database.favouriteDao()
        favourites.idsInYourOrder().forEachIndexed { index, id ->
            favourites.setPosition(id, index)
        }
    }

    /**
     * Deletes the stations this import added that no imported record refers to, as when every
     * record that named one was refused, except those the user added. A station the phone had keeps
     * its row.
     */
    suspend fun deleteUnusedStations() {
        val dao = database.stationDao()
        added.forEach { dao.deleteIfUnused(it, spare = null) }
    }
}

/**
 * What a track needs of an imported session: its [station], the times it holds, from [startedAt] to
 * [endsAt], its end or last-heard time, whichever is later, and its new [id], given once it is
 * written, before any track is read.
 */
private class ImportedSession(val station: String, val startedAt: Long, val endsAt: Long) {
    var id = 0L

    /** Whether [time] is within the session. */
    fun holds(time: Long) = time in startedAt..endsAt
}
