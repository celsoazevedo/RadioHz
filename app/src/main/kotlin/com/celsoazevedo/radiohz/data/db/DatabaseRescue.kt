package com.celsoazevedo.radiohz.data.db

import android.content.ContentValues
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import androidx.sqlite.db.SupportSQLiteDatabase
import com.celsoazevedo.radiohz.data.api.toApiStation
import com.celsoazevedo.radiohz.data.api.toEntity
import com.celsoazevedo.radiohz.data.editOf
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.recordingPlaceOrNull
import com.celsoazevedo.radiohz.data.songOf
import com.celsoazevedo.radiohz.data.sourceFormatOrNull
import com.celsoazevedo.radiohz.data.stationSourceOrNull
import com.celsoazevedo.radiohz.data.storedFormat
import com.celsoazevedo.radiohz.data.storedSourceFormat
import com.celsoazevedo.radiohz.data.validation.webAddress
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * What came back of the user's data when the database was kept aside and replaced (docs/data.md, a
 * damaged database): of the [favourites], with the stations the user added, the user's edits of
 * stations and the alarms, and of the [history], its listening sessions, tracks and recordings
 * index.
 */
data class Rescued(val favourites: Kept, val history: Kept) {
    /** Whether all came back, so that the user need not be told. */
    val whole: Boolean
        get() = favourites == Kept.All && history == Kept.All

    companion object {
        /** Nothing came back: the copy kept aside could not be read at all. */
        val NOTHING = Rescued(Kept.None, Kept.None)
    }
}

/** How much of one part of the user's data came back. */
enum class Kept {
    /** Every row that was there: none, when there were none. */
    All,

    /** Some rows, not all. */
    Some,

    /** None of the rows that were there. */
    None,
}

/**
 * The checks a record of the user's passes when it comes from outside the app's own writes, as a
 * backup's records do (docs/data.md, import): a time from the epoch to a day after [now], for a
 * clock that ran ahead; a session that ends and was last heard no earlier than it started; a
 * station as one from the network is checked.
 */
internal class RecordChecks(now: Instant) {
    private val latest = (now + LATEST_AFTER_NOW).toEpochMilli()

    /** Whether every time in [times], in milliseconds since the epoch, is from the epoch on. */
    fun dated(vararg times: Long?): Boolean = times.all { it == null || it in 0..latest }

    /** Whether a session's times are dated and in order. */
    fun session(startedAt: Long, endedAt: Long?, lastHeardAt: Long): Boolean =
        dated(startedAt, endedAt, lastHeardAt) &&
            lastHeardAt >= startedAt &&
            (endedAt == null || endedAt >= startedAt)

    /**
     * [station] after the checks of a station from the network (docs/data.md, untidy data), with
     * its source, or null when it is refused, as when its source is not one the app knows. The logo
     * of a station the user added that is an image from the phone keeps its name: the image is in
     * the files folder, which damage to the database does not touch.
     */
    fun station(station: StationEntity): StationEntity? {
        stationSourceOrNull(station.source) ?: return null
        val checked = station.toApiStation().toEntity() ?: return null
        val ownLogo = station.source == StoredSource.OWN && isOwnLogo(station.favicon)
        return checked.copy(
            source = station.source,
            favicon = if (ownLogo) station.favicon else checked.favicon,
        )
    }

    /**
     * [edit] of [station], a station that passed [station]'s checks, after the checks of an edit as
     * the user saves one (docs/data.md, station edits), or null when it is refused: an edit of a
     * station the user added, or one that keeps nothing of its own. A logo from the phone keeps its
     * name, as a station's does.
     */
    fun edit(edit: StationEditEntity, station: StationEntity): StationEditEntity? {
        if (station.source == StoredSource.OWN) return null
        val favicon = edit.favicon?.let { if (isOwnLogo(it)) it else webAddress(it) }
        return editOf(station, edit.name, favicon, edit.homepage)
    }

    /**
     * [alarm] as it can ring, or null when it is refused: at a time that is not one, or on days
     * that are not. The rest never costs the user the alarm: a choice the app does not offer
     * becomes its default (docs/features/alarms.md), a snooze to a time out of range ends, and a
     * time saved out of range is the oldest there is.
     */
    fun alarm(alarm: AlarmEntity): AlarmEntity? {
        if (alarm.hour !in 0..23 || alarm.minute !in 0..59 || alarm.days !in EVERY_DAYS) return null
        val defaults = Alarm(stationId = alarm.stationId, hour = alarm.hour, minute = alarm.minute)
        val snoozedUntil = alarm.snoozedUntil?.takeIf { dated(it.toEpochMilli()) }
        return alarm.copy(
            riseSeconds = alarm.riseSeconds.takeIf { it in Alarm.RISES } ?: defaults.riseSeconds,
            snoozeMinutes =
                alarm.snoozeMinutes.takeIf { it in Alarm.SNOOZES } ?: defaults.snoozeMinutes,
            snoozeLimit =
                if (alarm.snoozeLimit in Alarm.SNOOZE_LIMITS) alarm.snoozeLimit
                else defaults.snoozeLimit,
            playMinutes =
                if (alarm.playMinutes in Alarm.LENGTHS) alarm.playMinutes else defaults.playMinutes,
            snoozedUntil = snoozedUntil,
            snoozes = if (snoozedUntil == null) 0 else alarm.snoozes.coerceAtLeast(0),
            savedAt = alarm.savedAt.takeIf { dated(it.toEpochMilli()) } ?: Instant.EPOCH,
        )
    }

    private companion object {
        /** Every value of an alarm's days: a bit for each of the seven, none for once. */
        val EVERY_DAYS = 0 until (1 shl 7)

        val LATEST_AFTER_NOW: Duration = Duration.ofDays(1)
    }
}

/**
 * Reads the user's own data out of the database kept aside at [kept] into the empty database that
 * replaced it (docs/data.md, a damaged database): the favourites in their order, the stations the
 * user added, the user's edits of stations, the alarms, the listening sessions, the tracks and the
 * recordings index, with the stations they refer to. A copy of version 1, which had no edits, loses
 * none, and its recordings, which had no format converted from, come back converted from none; one
 * of version 1 or 2, which had no alarms, loses none of those. What the recorder learned of each
 * station's recordings is not read: it is learned again. Each table is read in the order of its
 * rows, a batch at a time; a batch that fails is read in smaller ones down to one row, and the rows
 * of a part that cannot be read are skipped, so that damage costs only the rows it touched. A copy
 * of another version of the schema is read as far as it has the tables and columns read here: the
 * rows of a table without them all are lost, and the tables and columns it has besides are left.
 * Every value passes [checks]; a row that fails them, or whose station could not be read, is lost.
 * The kept copy is only read.
 */
internal class DatabaseRescue(private val kept: File, private val checks: RecordChecks) {
    private var favouritesLost = false
    private var favouritesRead = 0
    private var historyLost = false
    private var historyRead = 0

    /**
     * Copies what can be read into [into], in one transaction, and says what came back. A write
     * that fails throws, and nothing is copied.
     */
    fun into(into: SupportSQLiteDatabase): Rescued {
        val from =
            try {
                opened(SQLiteDatabase.OPEN_READONLY)
            } catch (_: SQLiteReadOnlyDatabaseException) {
                // The journal of a transaction a process left unfinished, as Room keeps one on a
                // low-RAM phone, must be rolled back before the copy is read, which needs it open
                // to write. The copy is the app's own, and that gives its last committed state.
                try {
                    opened(SQLiteDatabase.OPEN_READWRITE)
                } catch (_: SQLiteException) {
                    null
                }
            } ?: return Rescued.NOTHING
        from.use { copy(it, into) }
        return Rescued(kept(favouritesRead, favouritesLost), kept(historyRead, historyLost))
    }

    /**
     * The copy, opened with [flags], or null when it cannot be opened or its own record of its
     * tables cannot be read, so that it gives nothing back. A copy SQLite cannot read without
     * writing to it throws [SQLiteReadOnlyDatabaseException].
     */
    private fun opened(flags: Int): SQLiteDatabase? {
        val database =
            try {
                // Damage makes the reads throw; the handler keeps Android from deleting the copy.
                SQLiteDatabase.openDatabase(kept.path, null, flags, DatabaseErrorHandler {})
            } catch (e: SQLiteException) {
                if (e is SQLiteReadOnlyDatabaseException) throw e
                return null
            }
        try {
            database.rawQuery("SELECT name FROM sqlite_master", null).use { it.count }
            return database
        } catch (e: SQLiteException) {
            database.close()
            if (e is SQLiteReadOnlyDatabaseException) throw e
            return null
        }
    }

    private fun kept(read: Int, lost: Boolean) =
        when {
            !lost -> Kept.All
            read > 0 -> Kept.Some
            else -> Kept.None
        }

    private fun copy(from: SQLiteDatabase, into: SupportSQLiteDatabase) {
        val favourites = mutableListOf<FavouriteEntity>()
        if (!from.eachRow("favourites", FAVOURITE, { it.favourite() }) { favourites += it }) {
            favouritesLost = true
        }
        if (favourites.removeAll { !checks.dated(it.addedAt.millis, it.playedAt?.millis) }) {
            favouritesLost = true
        }
        val sessions = mutableListOf<SessionEntity>()
        if (!from.eachRow("sessions", SESSION, { it.session() }) { sessions += it }) {
            historyLost = true
        }
        val badSessions = sessions.removeAll {
            !checks.session(it.startedAt.millis, it.endedAt?.millis, it.lastHeardAt.millis)
        }
        if (badSessions) historyLost = true
        val recordings = mutableListOf<RecordingEntity>()
        // A copy of version 1 has no format converted from, and its recordings still come back.
        val recordingColumns =
            if (from.knows("recordings", CONVERTED_FROM)) "$RECORDING, $CONVERTED_FROM"
            else RECORDING
        if (
            !from.eachRow("recordings", recordingColumns, { it.recording() }) { recordings += it }
        ) {
            historyLost = true
        }
        if (recordings.removeAll { !it.usable() }) historyLost = true
        val edits = mutableListOf<StationEditEntity>()
        if (
            from.hasTable(EDITS_TABLE) &&
                !from.eachRow(EDITS_TABLE, EDIT, { it.edit() }) { edits += it }
        ) {
            favouritesLost = true
        }
        val alarms = mutableListOf<AlarmEntity>()
        if (
            from.hasTable(ALARMS_TABLE) &&
                !from.eachRow(ALARMS_TABLE, ALARM, { it.alarm() }) { alarms += it }
        ) {
            favouritesLost = true
        }
        // The stations the tracks name, read first on their own: the tracks themselves, perhaps
        // hundreds of thousands, are read only as they are written.
        val needed = HashSet<String>()
        if (!from.eachRow("tracks", "station_id", { it.getString(1) }) { needed += it }) {
            historyLost = true
        }
        favourites.mapTo(needed) { it.stationId }
        sessions.mapTo(needed) { it.stationId }
        recordings.mapTo(needed) { it.stationId }
        edits.mapTo(needed) { it.stationId }
        alarms.mapTo(needed) { it.stationId }
        // A station that cannot be read costs the rows that refer to it, counted as they are
        // written; the other stations are the caches', not the user's.
        val stations = HashMap<String, StationEntity>()
        from.eachRow("stations", STATION, { it.station() }) { row ->
            if (row.id in needed || row.source == StoredSource.OWN) {
                checks.station(row)?.let { stations[it.id] = it }
            }
        }
        into.beginTransaction()
        try {
            for (station in stations.values) into.insert("stations", station.values())
            val kept = favourites.filter { it.stationId in stations }
            if (kept.size < favourites.size) favouritesLost = true
            // Numbered again from 0 without gaps, in the order they had.
            kept
                .sortedBy { it.position }
                .forEachIndexed { position, favourite ->
                    into.insert("favourites", favourite.copy(position = position).values())
                    favouritesRead++
                }
            val sessionIds = HashSet<Long>()
            for (session in sessions) {
                if (session.stationId !in stations) {
                    historyLost = true
                    continue
                }
                into.insert("sessions", session.values())
                sessionIds += session.id
                historyRead++
            }
            for (recording in recordings) {
                if (recording.stationId !in stations) {
                    historyLost = true
                    continue
                }
                into.insert("recordings", recording.values())
                historyRead++
            }
            for (edit in edits) {
                val checked = stations[edit.stationId]?.let { checks.edit(edit, it) }
                if (checked == null) {
                    favouritesLost = true
                    continue
                }
                into.insert(EDITS_TABLE, checked.values())
                favouritesRead++
            }
            for (alarm in alarms) {
                val checked = if (alarm.stationId in stations) checks.alarm(alarm) else null
                if (checked == null) {
                    favouritesLost = true
                    continue
                }
                into.insert(ALARMS_TABLE, checked.values())
                favouritesRead++
            }
            val tracksWhole =
                from.eachRow("tracks", TRACK, { it.track(stations, sessionIds) }) { track ->
                    if (track == null) {
                        historyLost = true
                    } else {
                        into.insert("tracks", track.values())
                        historyRead++
                    }
                }
            if (!tracksWhole) historyLost = true
            into.setTransactionSuccessful()
        } catch (failure: Throwable) {
            // After a full disk SQLite has rolled the transaction back by itself, and ending it
            // fails too: the first failure is the one that says what happened.
            try {
                into.endTransaction()
            } catch (end: Throwable) {
                failure.addSuppressed(end)
            }
            throw failure
        }
        into.endTransaction()
    }

    /**
     * The track at the cursor, checked, of a station kept, with its session's ID only if that
     * session was kept; null when it is lost.
     */
    private fun Cursor.track(
        stations: Map<String, StationEntity>,
        sessions: Set<Long>,
    ): TrackEntity? {
        val station = stations[getString(2)] ?: return null
        val playedAt = getLong(4)
        if (!checks.dated(playedAt)) return null
        val song = songOf(getString(5), station.name, station.homepage) ?: return null
        val session = if (isNull(3)) null else getLong(3).takeIf { it in sessions }
        return TrackEntity(
            getLong(1),
            station.id,
            session,
            Instant.ofEpochMilli(playedAt),
            song.text,
            song.artist,
            song.title,
        )
    }

    /** Whether a recording's row is dated and names a format and a place the app knows. */
    private fun RecordingEntity.usable(): Boolean =
        checks.dated(startedAt.millis) &&
            durationMs >= 0 &&
            sizeBytes >= 0 &&
            RecordingFormat.entries.any { storedFormat(it) == format } &&
            recordingPlaceOrNull(place) != null &&
            uri.isNotEmpty() &&
            fileName.isNotEmpty() &&
            volume.isNotEmpty()

    private fun SupportSQLiteDatabase.insert(table: String, values: ContentValues) {
        insert(table, SQLiteDatabase.CONFLICT_IGNORE, values)
    }

    private companion object {
        /** The rows read at once, when they can be. */
        const val BATCH = 500

        const val STATION =
            "id, name, url, url_resolved, homepage, favicon, tags, country_code, state, codec, " +
                "bitrate, hls, source"
        const val FAVOURITE = "station_id, position, added_at, played_at"
        const val SESSION = "id, station_id, started_at, ended_at, last_heard_at, sent_song_info"
        const val TRACK = "id, station_id, session_id, played_at, text"
        const val RECORDING =
            "id, station_id, started_at, duration_ms, size_bytes, format, uri, file_name, " +
                "in_progress, place, volume"
        const val CONVERTED_FROM = "converted_from"
        const val EDITS_TABLE = "station_edits"
        const val EDIT = "station_id, name, favicon, homepage"
        const val ALARMS_TABLE = "alarms"
        const val ALARM =
            "id, station_id, hour, minute, days, is_on, rise_seconds, snooze_minutes, " +
                "snooze_limit, play_minutes, vibrate, snoozed_until, snoozes, saved_at"

        val Instant.millis: Long
            get() = toEpochMilli()

        /**
         * Gives [use] each row of [table] that can be read, as [read] reads it from a cursor whose
         * first column is the row ID and then [columns], in the order of the row IDs; returns
         * whether every row was read. Rows are read [BATCH] at a time; a batch that fails is read
         * again in halves, down to one row, and past a row that cannot be read the next row that
         * can is found ([readableAfter]). A batch reaches [use] only once read whole, so no row is
         * given twice. A table without all of [columns], as in a copy of another version, gives no
         * row ([knows]), and was read whole only when it has none.
         */
        fun <T> SQLiteDatabase.eachRow(
            table: String,
            columns: String,
            read: (Cursor) -> T,
            use: (T) -> Unit,
        ): Boolean {
            if (!knows(table, columns)) return empty(table)
            var whole = true
            // The app's rows have row IDs from 1 on.
            var after = 0L
            var size = BATCH
            while (true) {
                val rows =
                    try {
                        rawQuery(
                                "SELECT rowid, $columns FROM $table WHERE rowid > ? " +
                                    "ORDER BY rowid LIMIT $size",
                                arrayOf(after.toString()),
                            )
                            .use { cursor ->
                                buildList<Pair<Long, T>> {
                                    while (cursor.moveToNext()) {
                                        add(cursor.getLong(0) to read(cursor))
                                    }
                                }
                            }
                    } catch (_: SQLiteException) {
                        null
                    }
                when {
                    rows == null && size > 1 -> size /= 2
                    rows == null -> {
                        whole = false
                        after = readableAfter(table, after) ?: return false
                        size = BATCH
                    }
                    else -> {
                        rows.forEach { use(it.second) }
                        if (rows.size < size) return whole
                        after = rows.last().first
                        size = minOf(size * 2, BATCH)
                    }
                }
            }
        }

        /**
         * The row ID past [after], not negative, where the next row cannot be read, from after
         * which rows can be read again, or null when none can: found by steps that double until a
         * read works, then by halving the last step, at most about 125 reads. The rows skipped are
         * those of the damaged part.
         */
        fun SQLiteDatabase.readableAfter(table: String, after: Long): Long? {
            var failing = after
            var step = 1L
            var working: Long
            while (true) {
                if (step > Long.MAX_VALUE - failing) return null
                working = failing + step
                if (readsAfter(table, working)) break
                failing = working
                if (step > Long.MAX_VALUE / 2) return null
                step *= 2
            }
            while (working - failing > 1) {
                val middle = failing + (working - failing) / 2
                if (readsAfter(table, middle)) working = middle else failing = middle
            }
            return working
        }

        /**
         * Whether [table] has every one of [columns], as a copy of another version of the schema
         * may not: one that does not cannot be read, and is not searched row by row. Its columns
         * that cannot be listed are left to the reads, which tell damage.
         */
        fun SQLiteDatabase.knows(table: String, columns: String): Boolean {
            val present =
                try {
                    rawQuery("PRAGMA table_info(`$table`)", null).use {
                        buildSet<String> { while (it.moveToNext()) add(it.getString(1)) }
                    }
                } catch (_: SQLiteException) {
                    return true
                }
            return columns.split(", ").all { it in present }
        }

        /**
         * Whether the copy has [table], as one of a version before the table's has not: it then had
         * no rows of it to lose.
         */
        fun SQLiteDatabase.hasTable(table: String): Boolean =
            rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
                    arrayOf(table),
                )
                .use { it.count > 0 }

        /** Whether [table] is there and has no row, so that none of its rows is lost. */
        fun SQLiteDatabase.empty(table: String): Boolean =
            try {
                rawQuery("SELECT 1 FROM `$table` LIMIT 1", null).use { it.count == 0 }
            } catch (_: SQLiteException) {
                false
            }

        /** Whether the first row after [after], if any, can be read. */
        fun SQLiteDatabase.readsAfter(table: String, after: Long): Boolean =
            try {
                rawQuery(
                        "SELECT rowid FROM $table WHERE rowid > ? ORDER BY rowid LIMIT 1",
                        arrayOf(after.toString()),
                    )
                    .use { it.count >= 0 }
            } catch (_: SQLiteException) {
                false
            }
    }
}

private fun Cursor.station() =
    StationEntity(
        id = getString(1),
        name = getString(2).orEmpty(),
        url = getString(3).orEmpty(),
        urlResolved = getString(4).orEmpty(),
        homepage = getString(5).orEmpty(),
        favicon = getString(6).orEmpty(),
        tags = getString(7).orEmpty(),
        countryCode = getString(8).orEmpty(),
        state = getString(9).orEmpty(),
        codec = getString(10).orEmpty(),
        bitrate = getInt(11),
        hls = getInt(12) != 0,
        source = getString(13).orEmpty(),
    )

private fun Cursor.edit() =
    StationEditEntity(
        stationId = getString(1),
        name = getString(2),
        favicon = getString(3),
        homepage = getString(4),
    )

private fun Cursor.alarm() =
    AlarmEntity(
        id = getLong(1),
        stationId = getString(2),
        hour = getInt(3),
        minute = getInt(4),
        days = getInt(5),
        on = getInt(6) != 0,
        riseSeconds = getInt(7),
        snoozeMinutes = getInt(8),
        snoozeLimit = if (isNull(9)) null else getInt(9),
        playMinutes = if (isNull(10)) null else getInt(10),
        vibrate = getInt(11) != 0,
        snoozedUntil = if (isNull(12)) null else Instant.ofEpochMilli(getLong(12)),
        snoozes = getInt(13),
        savedAt = Instant.ofEpochMilli(getLong(14)),
    )

private fun Cursor.favourite() =
    FavouriteEntity(
        stationId = getString(1),
        position = getInt(2),
        addedAt = Instant.ofEpochMilli(getLong(3)),
        playedAt = if (isNull(4)) null else Instant.ofEpochMilli(getLong(4)),
    )

private fun Cursor.session() =
    SessionEntity(
        id = getLong(1),
        stationId = getString(2),
        startedAt = Instant.ofEpochMilli(getLong(3)),
        endedAt = if (isNull(4)) null else Instant.ofEpochMilli(getLong(4)),
        lastHeardAt = Instant.ofEpochMilli(getLong(5)),
        sentSongInfo = getInt(6) != 0,
    )

private fun Cursor.recording() =
    RecordingEntity(
        id = getLong(1),
        stationId = getString(2),
        startedAt = Instant.ofEpochMilli(getLong(3)),
        durationMs = getLong(4),
        sizeBytes = getLong(5),
        format = getString(6).orEmpty(),
        uri = getString(7).orEmpty(),
        fileName = getString(8).orEmpty(),
        inProgress = getInt(9) != 0,
        place = getString(10).orEmpty(),
        volume = getString(11).orEmpty(),
        // A format the app does not know is none, and the recording is kept.
        convertedFrom =
            if (columnCount > 12) sourceFormatOrNull(getString(12))?.let(::storedSourceFormat)
            else null,
    )

private fun StationEntity.values() =
    ContentValues().apply {
        put("id", id)
        put("name", name)
        put("url", url)
        put("url_resolved", urlResolved)
        put("homepage", homepage)
        put("favicon", favicon)
        put("tags", tags)
        put("country_code", countryCode)
        put("state", state)
        put("codec", codec)
        put("bitrate", bitrate)
        put("hls", hls)
        put("source", source)
    }

private fun StationEditEntity.values() =
    ContentValues().apply {
        put("station_id", stationId)
        put("name", name)
        put("favicon", favicon)
        put("homepage", homepage)
    }

private fun AlarmEntity.values() =
    ContentValues().apply {
        put("id", id)
        put("station_id", stationId)
        put("hour", hour)
        put("minute", minute)
        put("days", days)
        put("is_on", on)
        put("rise_seconds", riseSeconds)
        put("snooze_minutes", snoozeMinutes)
        put("snooze_limit", snoozeLimit)
        put("play_minutes", playMinutes)
        put("vibrate", vibrate)
        put("snoozed_until", snoozedUntil?.toEpochMilli())
        put("snoozes", snoozes)
        put("saved_at", savedAt.toEpochMilli())
    }

private fun FavouriteEntity.values() =
    ContentValues().apply {
        put("station_id", stationId)
        put("position", position)
        put("added_at", addedAt.toEpochMilli())
        put("played_at", playedAt?.toEpochMilli())
    }

private fun SessionEntity.values() =
    ContentValues().apply {
        put("id", id)
        put("station_id", stationId)
        put("started_at", startedAt.toEpochMilli())
        put("ended_at", endedAt?.toEpochMilli())
        put("last_heard_at", lastHeardAt.toEpochMilli())
        put("sent_song_info", sentSongInfo)
    }

private fun TrackEntity.values() =
    ContentValues().apply {
        put("id", id)
        put("station_id", stationId)
        put("session_id", sessionId)
        put("played_at", playedAt.toEpochMilli())
        put("text", text)
        put("artist", artist)
        put("title", title)
    }

private fun RecordingEntity.values() =
    ContentValues().apply {
        put("id", id)
        put("station_id", stationId)
        put("started_at", startedAt.toEpochMilli())
        put("duration_ms", durationMs)
        put("size_bytes", sizeBytes)
        put("format", format)
        put("uri", uri)
        put("file_name", fileName)
        put("in_progress", inProgress)
        put("place", place)
        put("volume", volume)
        put("converted_from", convertedFrom)
    }
