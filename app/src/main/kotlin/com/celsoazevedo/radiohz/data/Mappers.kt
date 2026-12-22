package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.db.AlarmEntity
import com.celsoazevedo.radiohz.data.db.AlarmRow
import com.celsoazevedo.radiohz.data.db.FavouriteRow
import com.celsoazevedo.radiohz.data.db.RecordingRow
import com.celsoazevedo.radiohz.data.db.SessionRow
import com.celsoazevedo.radiohz.data.db.StationConversionEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.db.TrackRow
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.model.Track
import java.time.DayOfWeek
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds

/* Rows as stored, turned into the model types screens and the player use, and back. */

internal fun StationEntity.toModel() =
    Station(
        id = id,
        name = name,
        url = url,
        urlResolved = urlResolved,
        homepage = homepage,
        favicon = favicon,
        tags = tags,
        countryCode = countryCode,
        state = state,
        codec = codec,
        bitrate = bitrate,
        hls = hls,
        source = stationSource(source),
    )

internal fun Station.toEntity() =
    StationEntity(
        id = id,
        name = name,
        url = url,
        urlResolved = urlResolved,
        homepage = homepage,
        favicon = favicon,
        tags = tags,
        countryCode = countryCode,
        state = state,
        codec = codec,
        bitrate = bitrate,
        hls = hls,
        source = storedSource(source),
    )

internal fun FavouriteRow.toModel() = Favourite(station.toModel(), position, addedAt, playedAt)

internal fun SessionRow.toModel() =
    Session(id, station.toModel(), startedAt, endedAt, songCount, sentSongInfo)

internal fun TrackRow.toModel() = Track(id, playedAt, Song(text, artist, title), stationName)

internal fun RecordingRow.toModel() =
    Recording(
        id = id,
        station = station.toModel(),
        startedAt = startedAt,
        duration = durationMs.milliseconds,
        sizeBytes = sizeBytes,
        format = recordingFormat(format),
        uri = uri,
        fileName = fileName,
        inProgress = inProgress,
        place = recordingPlace(place),
        volume = volume,
        convertedFrom = sourceFormatOrNull(convertedFrom),
    )

internal fun StationConversionEntity.toModel() =
    StationConversion(stationId, changesFormat, changeMessages, conversionMessages)

internal fun StationConversion.toEntity() =
    StationConversionEntity(stationId, changesFormat, changeMessages, conversionMessages)

internal fun AlarmRow.toModel() = StationAlarm(alarm.toModel(), station.toModel())

internal fun AlarmEntity.toModel() =
    Alarm(
        id = id,
        stationId = stationId,
        hour = hour,
        minute = minute,
        days = DayOfWeek.entries.filter { days and dayBit(it) != 0 }.toSet(),
        on = on,
        riseSeconds = riseSeconds,
        snoozeMinutes = snoozeMinutes,
        snoozeLimit = snoozeLimit,
        playMinutes = playMinutes,
        vibrate = vibrate,
        snoozedUntil = snoozedUntil,
        snoozes = snoozes,
        savedAt = savedAt,
    )

internal fun Alarm.toEntity(savedAt: Instant) =
    AlarmEntity(
        id = id,
        stationId = stationId,
        hour = hour,
        minute = minute,
        days = days.sumOf(::dayBit),
        on = on,
        riseSeconds = riseSeconds,
        snoozeMinutes = snoozeMinutes,
        snoozeLimit = snoozeLimit,
        playMinutes = playMinutes,
        vibrate = vibrate,
        snoozedUntil = snoozedUntil,
        snoozes = snoozes,
        savedAt = savedAt,
    )

/** The bit of [day] in the `days` column of an alarm: Monday's the lowest. */
private fun dayBit(day: DayOfWeek): Int = 1 shl day.ordinal

/**
 * The `format` column's value for [format], the file's extension: `mp3`, `aac`, `opus`, `ogg` or
 * `flac` (docs/data.md, schema).
 */
internal fun storedFormat(format: RecordingFormat): String =
    when (format) {
        RecordingFormat.Mp3 -> "mp3"
        RecordingFormat.Aac -> "aac"
        RecordingFormat.Opus -> "opus"
        RecordingFormat.Vorbis -> "ogg"
        RecordingFormat.Flac -> "flac"
    }

/**
 * The `place` column's value for [place]: `phone`, `sd_card`, `usb` or `folder`, as the setting
 * stores it (docs/data.md, schema).
 */
internal fun storedPlace(place: RecordingPlace): String =
    when (place) {
        RecordingPlace.Phone -> "phone"
        RecordingPlace.SdCard -> "sd_card"
        RecordingPlace.UsbDrive -> "usb"
        RecordingPlace.Folder -> "folder"
    }

/**
 * The `converted_from` column's value for [format]: `mp3`, `aac`, `aac_plus`, `vorbis`, `opus`,
 * `flac` or `other` (docs/data.md, schema).
 */
internal fun storedSourceFormat(format: SourceFormat): String =
    when (format) {
        SourceFormat.Mp3 -> "mp3"
        SourceFormat.Aac -> "aac"
        SourceFormat.AacPlus -> "aac_plus"
        SourceFormat.Vorbis -> "vorbis"
        SourceFormat.Opus -> "opus"
        SourceFormat.Flac -> "flac"
        SourceFormat.Other -> "other"
    }

/** The format stored as [stored] in the `converted_from` column, or null when it is none. */
internal fun sourceFormatOrNull(stored: String?): SourceFormat? =
    SourceFormat.entries.firstOrNull { storedSourceFormat(it) == stored }

/** The place stored as [stored], in the `place` column or the setting, or null if none is. */
internal fun recordingPlaceOrNull(stored: String?): RecordingPlace? =
    RecordingPlace.entries.firstOrNull { storedPlace(it) == stored }

/** The `source` column's value for [source] (docs/data.md, schema). */
internal fun storedSource(source: StationSource): String =
    when (source) {
        StationSource.RadioBrowser -> StoredSource.RADIO_BROWSER
        StationSource.Own -> StoredSource.OWN
        StationSource.Icecast -> StoredSource.ICECAST
    }

/** The source stored as [stored] in the `source` column, or null when it is none of them. */
internal fun stationSourceOrNull(stored: String?): StationSource? =
    StationSource.entries.firstOrNull { storedSource(it) == stored }

private fun stationSource(stored: String): StationSource = checkNotNull(stationSourceOrNull(stored))

private fun recordingPlace(stored: String): RecordingPlace =
    checkNotNull(recordingPlaceOrNull(stored))

private fun recordingFormat(stored: String): RecordingFormat =
    RecordingFormat.entries.first { storedFormat(it) == stored }
