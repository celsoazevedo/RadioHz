package com.celsoazevedo.radiohz.data.validation

import java.text.Normalizer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * The longest recording file name, in UTF-8 bytes: the 255-byte limit of Android's file systems,
 * less room for the `.pending-<expiry>-` prefix the media store adds while a file is pending.
 */
const val MAX_FILE_NAME_BYTES = 235

/**
 * The file name of a recording (docs/playback.md, file name): `YYYYMMDD-HHMM_StationName.ext`, from
 * the local time the recording started. The station name is put in Unicode's composed form (NFC),
 * white space becomes underscores, and file-system-unsafe characters and what any text loses
 * ([stripUnsafe]) are removed. The name is cut, at a character boundary, so that the whole stays
 * within [MAX_FILE_NAME_BYTES]. A station name with nothing usable left, or nothing that shows,
 * gives `YYYYMMDD-HHMM.ext`.
 *
 * @param extension The extension without its dot, for example `aac`.
 */
fun recordingFileName(startedAt: LocalDateTime, stationName: String, extension: String): String {
    val time = FILE_NAME_TIME.format(startedAt)
    val suffix = ".$extension"
    val budget = MAX_FILE_NAME_BYTES - utf8Length(time) - "_".length - utf8Length(suffix)
    val name = fileNamePart(stationName, budget)
    return if (name.isEmpty()) "$time$suffix" else "${time}_$name$suffix"
}

/**
 * A recording's file name read back (docs/playback.md, recovery and missing files): when it
 * started, local time, its [extension] without its dot, and the [name] [recordingFileName] gave it,
 * without the number Android adds to a name that clashes.
 */
data class RecordingFileName(val startedAt: LocalDateTime, val extension: String, val name: String)

/**
 * The parts of [fileName], a name [recordingFileName] made, perhaps with the number Android adds to
 * a name that clashes ("20261206-2114_KEXP (1).mp3"), or null when it is not such a name.
 */
fun recordingFileNameOrNull(fileName: String): RecordingFileName? {
    val match = RECORDING_NAME.matchEntire(fileName) ?: return null
    val (time, station, extension) = match.destructured
    val startedAt =
        try {
            LocalDateTime.parse(time, FILE_NAME_TIME)
        } catch (_: DateTimeParseException) {
            return null
        }
    return RecordingFileName(startedAt, extension, "$time$station.$extension")
}

/** A recording's name: its time, its station's name after an underscore, a number, its type. */
private val RECORDING_NAME = Regex("""(\d{8}-\d{4})(_.*?)?(?: \(\d+\))?\.([a-z0-9]+)""")

/**
 * [text] made safe for a file name and cut to at most [maxBytes] UTF-8 bytes. It is composed before
 * the checks, so that marks are counted as they are kept, and again after them, since a removed
 * character can bring a letter and its accent together. Unsafe characters go first, so that none
 * can separate two runs of marks that would then stack on one letter.
 */
internal fun fileNamePart(text: String, maxBytes: Int): String {
    val composed = Normalizer.normalize(text, Normalizer.Form.NFC).filterNot { it in FILE_UNSAFE }
    val safe = collapseWhiteSpace(Normalizer.normalize(stripUnsafe(composed), Normalizer.Form.NFC))
    return emptyIfInvisible(cutAtBoundary(safe, utf8Prefix(safe, maxBytes))).replace(' ', '_')
}

/** Characters that FAT, exFAT or Windows refuse in a file name. */
private const val FILE_UNSAFE = "\"*/:<>?\\|"

/** The time at the start of the names of recordings and backups: YYYYMMDD-HHMM. */
internal val FILE_NAME_TIME: DateTimeFormatter =
    DateTimeFormatter.ofPattern("uuuuMMdd-HHmm", Locale.ROOT)

/** The length, in chars, of the longest run of whole code points from the start that fits. */
private fun utf8Prefix(text: String, maxBytes: Int): Int {
    var bytes = 0
    var i = 0
    while (i < text.length) {
        val c = text.codePointAt(i)
        bytes += utf8Length(c)
        if (bytes > maxBytes) return i
        i += Character.charCount(c)
    }
    return i
}

private fun utf8Length(text: String): Int = text.toByteArray(Charsets.UTF_8).size

private fun utf8Length(codePoint: Int): Int =
    when {
        codePoint < 0x80 -> 1
        codePoint < 0x800 -> 2
        codePoint < 0x10000 -> 3
        else -> 4
    }
