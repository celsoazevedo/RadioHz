package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import java.net.URLDecoder

/**
 * [value], one value of song information as the station sent it, with the encodings undone that a
 * station's software left in it (docs/playback.md, song information), in this order:
 * - UTF-8 read as ISO-8859-1 and sent as UTF-8 again ("SÃ£o Paulo"): when every character is one
 *   byte in ISO-8859-1 and those bytes are UTF-8 with more than ASCII in it;
 * - HTML's numeric entities, and `amp`, `lt`, `gt`, `quot`, `apos` and `nbsp`, once;
 * - JSON's `\uXXXX`, `\/` and `\"`;
 * - the encoding of a web form, `+` for a space and `%27`: only when there is no white space at all
 *   and `+-+` is there, where an artist and a title meet.
 *
 * Reads only as much of [value] as a title is read for its cap. What it gives is as untrusted as
 * [value], so it is cleaned after this, not before: cleaning removes control characters that the
 * first needs, and must remove those that the others may give.
 */
internal fun decoded(value: String): String {
    val once = fromTwiceEncoded(value.take(TextCap.Song.readLength))
    val text = ESCAPE.replace(ENTITY.replace(once, ::entity)) { escape(it) }
    val form = text.trim()
    return if ("+-+" !in form || form.any(Char::isWhitespace)) text else fromWebForm(form)
}

private fun fromTwiceEncoded(text: String): String =
    if (text.all { it <= '\u00FF' } && text.any { it >= '\u0080' }) {
        decodeOrNull(text.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) ?: text
    } else {
        text
    }

/** The character an [ENTITY] names, or the entity itself when its number is no character's. */
private fun entity(match: MatchResult): String {
    val (decimal, hexadecimal, name) = match.destructured
    if (name.isNotEmpty()) return ENTITIES.getValue(name)
    val code = if (decimal.isNotEmpty()) decimal.toInt() else hexadecimal.toInt(radix = 16)
    return if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
}

private fun escape(match: MatchResult): String {
    val (code, character) = match.destructured
    return if (code.isEmpty()) character else code.toInt(radix = 16).toChar().toString()
}

private fun fromWebForm(text: String): String =
    try {
        URLDecoder.decode(text, "UTF-8")
    } catch (_: IllegalArgumentException) {
        // A percent sign that starts no code: it is the title's own.
        text.replace('+', ' ')
    }

private val ENTITIES =
    mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0")
private val ENTITY =
    Regex("""&(?:#([0-9]{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos|nbsp));""")
private val ESCAPE = Regex("""\\(?:u([0-9a-fA-F]{4})|([/"]))""")

/**
 * The song in [text], song information already cleaned, without what a station's software sends
 * around it, or an empty string when [text] is not a song (docs/playback.md, song information): it
 * is read from the layouts of the software that sends fields in its place ([songInLayout]), with
 * the artist put first when [titleComesFirst]; a marker of an advert ([isAdvertMarker]), a name for
 * a song not known and a text with nothing to read are no song. Every rule is narrow, since a title
 * shown with something beside it is better than a title lost.
 */
internal fun plainSong(text: String, titleComesFirst: Boolean): String {
    val sent = withoutLooseHyphens(text)
    var song = songInLayout(sent) ?: sent
    if (titleComesFirst) song = artistFirst(song)
    song = withoutAdvertTag(song)
    if (isAdvertMarker(song)) return ""
    if (song.startsWith(NOW_PLAYING, ignoreCase = true)) song = song.drop(NOW_PLAYING.length)
    song = withoutPlaceholders(song.trim())
    song = withoutLooseHyphens(withoutEnding(song))
    return if (hasNothingToRead(song)) "" else cleanText(song, TextCap.Song)
}

/** [text] without the hyphens left at its ends by an artist or a title that is not there. */
private fun withoutLooseHyphens(text: String): String {
    var start = 0
    var end = text.length
    while (text.startsWith("- ", start)) start += 2
    while (end - 2 >= start && text.startsWith(" -", end - 2)) end -= 2
    return text.substring(start, end)
}

/**
 * The song when [text] has the layout of one of the providers known to send fields in place of the
 * song, an empty string when it says that something else is on air, or null for any other text.
 */
private fun songInLayout(text: String): String? =
    iHeartSong(text)
        ?: unitedMusicSong(text)
        ?: rdsSong(text)
        ?: hotmixSong(text)
        ?: jsonAnswer(text)

/** The song in iHeart's fields, or an empty string when their item is not one ([iHeartItem]). */
private fun iHeartSong(text: String): String? =
    iHeartItem(text)?.let { if (it.isSong) joined(listOf(it.artist, it.title)) else "" }

/** What one of iHeart's stations has on air, read from the fields it sends in place of the song. */
internal class IHeartItem(val artist: String, val title: String, spot: String) {
    val isSong = isIHeartSong(spot, artist)
}

/**
 * The item in [sent], song information already cleaned, or null when it has neither of iHeart's two
 * layouts:
 * - `Artist - text="Title" song_spot="M" ...`: the title ends at the first quote that another
 *   field, a name with `="`, follows, since it may hold quotes itself. Without a `song_spot` it is
 *   not a song.
 * - `title="Title",artist="Artist",url="song_spot=..."`.
 *
 * `song_spot` says whether either is a song ([isIHeartSong]).
 */
internal fun iHeartItem(sent: String): IHeartItem? {
    val text = withoutLooseHyphens(sent)
    val artist: String
    val title: String
    val spot: String
    if (text.startsWith(TITLE_FIELD)) {
        val artistAt = text.indexOf(ARTIST_FIELD, TITLE_FIELD.length)
        val urlAt =
            if (artistAt < 0) -1 else text.indexOf("\",url=\"", artistAt + ARTIST_FIELD.length)
        if (urlAt < 0) return null
        title = text.substring(TITLE_FIELD.length, artistAt)
        artist = text.substring(artistAt + ARTIST_FIELD.length, urlAt)
        spot = quotedField(text, "song_spot") ?: "M"
    } else {
        val field = if (text.startsWith(TEXT_FIELD)) 0 else text.indexOf(SEPARATOR + TEXT_FIELD)
        if (field < 0) return null
        val titleAt = text.indexOf(TEXT_FIELD, field) + TEXT_FIELD.length
        val next = NEXT_FIELD.find(text, titleAt) ?: return null
        title = text.substring(titleAt, next.range.first)
        artist = text.substring(0, field)
        spot = quotedField(text, "song_spot").orEmpty()
    }
    return IHeartItem(artist, title, spot)
}

private const val TITLE_FIELD = "title=\""
private const val ARTIST_FIELD = "\",artist=\""
private const val TEXT_FIELD = "text=\""
private val NEXT_FIELD = Regex("\" [A-Za-z_]{1,32}=\"")

/**
 * Whether an item with iHeart's field `song_spot` as [spot] and [artist] is a song: `M` is, and `F`
 * is when it has an artist, since a promotion has none, or `null`. `T` is an advert, the station's
 * own name or a programme.
 */
internal fun isIHeartSong(spot: String, artist: String): Boolean =
    artist != "null" && (spot == "M" || (spot == "F" && artist.isNotBlank()))

/**
 * The layouts of United Music, the streams of Mediaset's Italian stations, fields between `~`:
 * artist, title, album, year, recording code, length, start, end and station; or title, artist and
 * the rest, with the seconds played and an ID after the station. The start is a date and time.
 */
private fun unitedMusicSong(text: String): String? {
    val fields = text.split('~').map(String::trim)
    if (fields.size !in listOf(9, 11) || !DATE_AND_TIME.containsMatchIn(fields[6])) return null
    val (first, second) = fields
    if (first.isEmpty() || second.isEmpty()) return ""
    return joined(if (fields.size == 9) listOf(first, second) else listOf(second, first))
}

private val DATE_AND_TIME = Regex("""^[0-9]{4}-[0-9]{2}-[0-9]{2}T""")

/**
 * The layouts of RDS, the Italian network, fields between `*`: `Song`, title, artist, year and a
 * UUID; or, with a space on both sides of each `*`, title, artist and a number of six or seven
 * digits, so that neither 1986 nor 20261229 is one. A first field of [RDS_BREAKS], with a UUID or a
 * number last, is what the station plays between songs: a number of five digits or more, or -1.
 */
private fun rdsSong(text: String): String? {
    val fields = text.split('*').map(String::trim)
    val spaced = text.split(" * ")
    val isUuid = UUID.matches(fields.last())
    return when {
        fields[0].uppercase() in RDS_BREAKS && (isUuid || BREAK_NUMBER.matches(spaced.last())) -> ""
        fields.size == 5 && fields[0] == "Song" && isUuid -> joined(listOf(fields[2], fields[1]))
        spaced.size == 3 && SONG_NUMBER.matches(spaced[2]) -> joined(listOf(spaced[1], spaced[0]))
        else -> null
    }
}

private val RDS_BREAKS = setOf("LINK", "SPOT", "AD_BREAK")
private val SONG_NUMBER = Regex("""[0-9]{6,7}""")
private val BREAK_NUMBER = Regex("""-1|[0-9]{5,18}""")

/** Hotmix Radio's layout: the song, a number, a letter and a UUID, between `||`. */
private fun hotmixSong(text: String): String? {
    val fields = text.split("||").map(String::trim)
    return if (fields.size == 4 && UUID.matches(fields[3])) fields[0] else null
}

private val UUID = Regex("""[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}""")

/** A JSON object, as the answer of a server that a station's software sends on: no song. */
private fun jsonAnswer(text: String): String? =
    if (text.startsWith('{') && text.drop(1).trimStart().startsWith('"')) "" else null

/**
 * [text], a title and an artist, as "Artist - Title": split at the last " - ", since the title may
 * hold others.
 */
private fun artistFirst(text: String): String {
    val split = text.lastIndexOf(SEPARATOR)
    return if (split < 0) text
    else text.substring(split + SEPARATOR.length) + SEPARATOR + text.substring(0, split)
}

/** [text] without a first part `ADWTAG_` and digits, with which some mark an advert's place. */
private fun withoutAdvertTag(text: String): String {
    val tag = ADVERT_TAG.find(text) ?: return text
    return text.substring(tag.range.last + 1)
}

private val ADVERT_TAG = Regex("""^ADWTAG_[0-9_]{1,32} - """)

/**
 * Whether [text] is one of the texts that a station's software sends in the song's place while
 * adverts play, or while it has nothing to play: the whole text, in any case, or a text with one of
 * the two sentences that say the station goes on after them. No word is looked for in other texts,
 * where it may be a title's.
 */
private fun isAdvertMarker(text: String): Boolean {
    val lower = text.lowercase()
    return lower in ADVERT_MARKERS ||
        ADVERT_MARKER.matches(lower) ||
        ADVERT_SENTENCES.any { it in lower }
}

private val ADVERT_MARKERS =
    setOf(
        "ais_ad_break",
        "ad_start",
        "ad_stop",
        "advertisement",
        "commercial break",
        "ad|main - commercial break",
        "airtime - offline",
        "empty playlist",
    )
private val ADVERT_MARKER =
    Regex(
        """ad [0-9]{1,2}|stop adbreak(?: [0-9]{1,2})?|ais_break_id_[0-9]{1,18}_[a-z]{1,16}|""" +
            """(?:\S{1,100} - )?start_ad_break|adwtag_[0-9_]{1,32}|adinject_length_[0-9]{1,18}|""" +
            """asset stop [0-9:]{1,16} \S{1,64}""",
    )
private val ADVERT_SENTENCES =
    listOf("this station will continue after this break", "be right back after this message")

/**
 * [text] without a first part that says the artist is not known, or an empty string when what is
 * left only says that the song is not: the whole of it, in any case, is one of [PLACEHOLDERS] or,
 * after such an artist, a track's number.
 */
private fun withoutPlaceholders(text: String): String {
    val split = text.indexOf(SEPARATOR)
    val noArtist = split >= 0 && text.substring(0, split).lowercase() in NO_ARTIST
    val title = if (noArtist) text.substring(split + SEPARATOR.length).trim() else text
    val lower = title.lowercase()
    return if (lower in PLACEHOLDERS || (noArtist && TRACK.matches(lower))) "" else title
}

private val NO_ARTIST = setOf("unknown", "unknown artist", "no artist")
private val PLACEHOLDERS =
    NO_ARTIST +
        setOf(
            "unknown title",
            "untitled",
            "no title",
            "n/a",
            "null",
            "undefined",
            "none",
            "now playing info goes here",
        )
private val TRACK = Regex("""track ?[0-9]{0,9}""")

private const val NOW_PLAYING = "now playing:"

/**
 * [text] without what some software puts after the song: a file's ending; ` §` and a number, as
 * Skyrock's stations send; and ` - 0:00`, as Relax FM's do. No other time, which may be a title.
 */
private fun withoutEnding(text: String): String {
    val ending = FILE_ENDINGS.firstOrNull { text.endsWith(it, ignoreCase = true) }
    val song = text.dropLast(ending?.length ?: 0).removeSuffix(" - 0:00")
    val number = song.lastIndexOf(" §")
    val isNumbered = number >= 0 && TITLE_NUMBER.matches(song.substring(number + 2))
    return (if (isNumbered) song.substring(0, number) else song).trim()
}

private val TITLE_NUMBER = Regex("""[0-9]{1,18}""")
private val FILE_ENDINGS = listOf(".mp3", ".m4a", ".wav", ".aac", ".flac", ".ogg", ".wma")

/**
 * Whether [text] is only ASCII punctuation, dashes, spaces and the mark of a character that could
 * not be read. A letter, a digit or a symbol of any script is something to read.
 */
private fun hasNothingToRead(text: String): Boolean = text.all {
    it == ' ' ||
        it in '!'..'/' ||
        it in ':'..'@' ||
        it in '['..'`' ||
        it in '{'..'~' ||
        it.category == CharCategory.DASH_PUNCTUATION ||
        it == '\uFFFD'
}
