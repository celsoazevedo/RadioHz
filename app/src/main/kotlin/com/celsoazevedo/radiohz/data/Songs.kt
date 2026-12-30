package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.isMark
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull

/**
 * Song information as the app keeps it (docs/data.md, history), from the stream or a backup, for
 * the station named [stationName] whose website is [stationHomepage] (either may be empty): cleaned
 * and capped as untrusted text; then what is the station's own at its start and end is dropped
 * ([songAlone]); then what is left is split at its first " - " into artist and title when both
 * parts are left. Null when no text is left. The player, history and the backup import all build
 * songs here, so a song built again from its own text, for the same station, is the same song.
 */
fun songOf(raw: String?, stationName: String, stationHomepage: String): Song? {
    val sent = cleanText(raw, TextCap.Song)
    if (sent.isEmpty()) return null
    val text = songAlone(sent, StationMarks(stationName, stationHomepage))
    val split = text.indexOf(SEPARATOR)
    val artist = if (split < 0) "" else text.substring(0, split).trim()
    val title = if (split < 0) "" else text.substring(split + SEPARATOR.length).trim()
    return if (artist.isEmpty() || title.isEmpty()) Song(text, null, null)
    else Song(text, artist, title)
}

/**
 * [text] without the station's name and a colon before it ([withoutStationPrefix]), an address set
 * off after it ([withoutAddressAtEnd]) and the parts that are the station's own
 * ([withoutStationParts]), again until none is left, since dropping one may bring out another: so
 * the song built again from its own text is the same. Each round shortens the text, which is
 * capped.
 */
private tailrec fun songAlone(text: String, station: StationMarks): String {
    val song =
        withoutStationParts(
            withoutAddressAtEnd(withoutStationPrefix(text, station), station),
            station,
        )
    return if (song == text) text else songAlone(song, station)
}

/**
 * [text] without [StationMarks.name] and a colon before it, as in "VOX FM: Artist - Title", when an
 * artist and a title follow. Only the whole name, of two words or more: on a station named after a
 * composer, "Mozart: Requiem - Karl Böhm" is the song.
 */
private fun withoutStationPrefix(text: String, station: StationMarks): String {
    if (!station.hasLongName || !text.startsWith(station.name + ":", ignoreCase = true)) return text
    val song = cleanText(text.substring(station.name.length + 1), TextCap.Song)
    return if (SEPARATOR in song) song else text
}

/**
 * [text] without the web addresses set off after the song: each one that starts right after three
 * asterisks or two bars between spaces, with all that follows it, or in the brackets that end the
 * text. Without this an address would take the title with it ([withoutStationParts]): "Artist -
 * Title *** www.x.example" is a song. [text] is kept when nothing would be left before the address,
 * or a last part that names the station.
 */
private tailrec fun withoutAddressAtEnd(text: String, station: StationMarks): String {
    val mark =
        ADDRESS_MARK.findAll(text).firstOrNull { mark ->
            station.holdsAddress(text.substring(mark.range.last + 1).substringBefore(' '))
        }
    val bracket = openingBracket(text)
    val end =
        when {
            mark != null -> mark.range.first
            bracket >= 0 && station.holdsAddress(text.substring(bracket)) -> bracket
            else -> return text
        }
    val song = cleanText(text.substring(0, end), TextCap.Song)
    // A slogan with an address, "Harbour Jazz (www.x.example)", goes whole as a part.
    val isSlogan = station.isNamedIn(song.substringAfterLast(SEPARATOR))
    return if (song.isEmpty() || isSlogan) text else withoutAddressAtEnd(song, station)
}

/** What some stations write before their web address, after the song. */
private val ADDRESS_MARK = Regex(""" (?:\*\*\*|\|\|) """)

/** Where the brackets that end [text] open, or -1: none do, or they hold others. */
private fun openingBracket(text: String): Int {
    val opening = BRACKETS[text.lastOrNull()] ?: return -1
    val at = text.lastIndexOf(opening)
    return if (at >= 0 && text.indexOf(text.last(), at) == text.lastIndex) at else -1
}

/** The brackets that may hold an address, by the one that closes them. */
private val BRACKETS = mapOf(')' to '(', ']' to '[', '}' to '{')

/**
 * [text] without its first parts, then its last parts, while each is the station's own: the parts
 * are what " - " separates, so a part in the middle, between two that are kept, is never dropped. A
 * station is often named after an artist or a song ("Pink Floyd", "Sweet Dreams"), so a part that
 * holds its name goes only when at least two parts are left: when fewer would be, only the parts
 * with a web address go, from each end up to the first part kept. When every part is the station's
 * own, or what is left would show nothing, [text] is kept whole: song information is never dropped
 * entirely.
 *
 * A second pass drops nothing: with two parts or more left, neither end is the station's own; with
 * one, the station's own parts are those the first pass dropped, and the same one is left.
 */
private fun withoutStationParts(text: String, station: StationMarks): String {
    val parts = text.split(SEPARATOR)
    var kept = parts.keptBetween(station::owns)
    if (kept.first == kept.last) {
        if (station.owns(parts[kept.first])) return text
        kept = parts.keptBetween(station::holdsAddress)
    }
    if (kept == parts.indices) return text
    return cleanText(parts.slice(kept).joinToString(SEPARATOR), TextCap.Song).ifEmpty { text }
}

/**
 * The indices of these parts left once the first parts, then the last parts, are dropped while
 * [drops] holds for each; at least one part is always left.
 */
private fun List<String>.keptBetween(drops: (String) -> Boolean): IntRange {
    var first = 0
    var last = lastIndex
    while (first < last && drops(this[first])) first++
    while (last > first && drops(this[last])) last--
    return first..last
}

/**
 * What tells a part of song information as a station's own: its whole name, or a web address. When
 * in doubt a part is kept, since a song shown with a slogan beside it is better than a song lost.
 */
private class StationMarks(name: String, homepage: String) {
    /** The name as the text is compared with it: cleaned as the text is. */
    val name = cleanText(name, TextCap.StationName)
    private val nameWords = words(name)

    /** Whether the name has more than one word, so is less often a name of the song's own. */
    val hasLongName = nameWords.size > 1

    /**
     * Whether the name is sure enough to tell a part by: it has at least two words of
     * [SURE_WORD_LENGTH] letters or digits or more. A name of one word, as "Radio", "FM", "Kiss" or
     * "Heart", is also a word of many songs ("Kiss from a Rose", "Heart of Glass"), and short words
     * ("FM", "The", "1") add nothing to tell it by: "Kiss FM", "BBC Radio 1" and "The Bridge" never
     * count, while "Radio Paradise" and "Heart London" do.
     */
    private val nameIsSure =
        nameWords.count { word ->
            word.codePoints().filter(Character::isLetterOrDigit).count() >= SURE_WORD_LENGTH
        } >= 2

    /** The website's host without a first `www.`, when it has a dot left: `radioparadise.com`. */
    private val host = webAddressOrNull(homepage)?.host?.removePrefix("www.")?.takeIf { '.' in it }

    /**
     * Whether [part] is the station's own: it names the station ([isNamedIn]), or holds a web
     * address ([holdsAddress]).
     */
    fun owns(part: String): Boolean = isNamedIn(part) || holdsAddress(part)

    /**
     * Whether [part] holds the station's whole name, if it is sure, word by word without case,
     * spacing or punctuation ("RADIO-PARADISE.", "RadioParadise"), never within a longer word.
     */
    fun isNamedIn(part: String): Boolean = nameIsSure && holdsName(words(part))

    /**
     * Whether [part] holds a web address that starts with `http://`, `https://` or `www.`, or the
     * host of the station's website, never within a longer word or host.
     */
    fun holdsAddress(part: String): Boolean {
        val lower = part.lowercase()
        return ADDRESS_STARTS.any { start -> lower.holds(start, endsAtBoundary = false) } ||
            (host != null && lower.holds(host, endsAtBoundary = true))
    }

    /** Whether some run of whole [words] reads, joined, as the name's words joined. */
    private fun holdsName(words: List<String>): Boolean {
        val wanted = nameWords.joinToString("")
        for (start in words.indices) {
            val joined = StringBuilder()
            for (word in words.subList(start, words.size)) {
                joined.append(word)
                if (joined.length >= wanted.length) break
            }
            if (joined.toString() == wanted) return true
        }
        return false
    }
}

/**
 * The words of [text] in lower case: its runs of letters, digits and the marks on them, so that
 * spacing and punctuation separate words and are otherwise ignored.
 */
private fun words(text: String): List<String> {
    val words = mutableListOf<String>()
    val word = StringBuilder()
    text.lowercase().codePoints().forEach { c ->
        if (Character.isLetterOrDigit(c) || isMark(c)) {
            word.appendCodePoint(c)
        } else if (word.isNotEmpty()) {
            words += word.toString()
            word.clear()
        }
    }
    if (word.isNotEmpty()) words += word.toString()
    return words
}

/**
 * Whether this text holds [address] where no letter or digit comes before it, nor a hyphen, so not
 * within a longer word or host ("awww." holds no `www.`, "max.fm" no `x.fm`). With
 * [endsAtBoundary], a host, the same holds after it, and a dot after it may only end the sentence:
 * "radioparadise.com.au" holds no `radioparadise.com`.
 */
private fun String.holds(address: String, endsAtBoundary: Boolean): Boolean {
    var at = indexOf(address)
    while (at >= 0) {
        val end = at + address.length
        val before = at == 0 || !isHostCharacter(this[at - 1])
        val after =
            !endsAtBoundary ||
                end == length ||
                (!isHostCharacter(this[end]) &&
                    !(this[end] == '.' && end + 1 < length && isHostCharacter(this[end + 1])))
        if (before && after) return true
        at = indexOf(address, at + 1)
    }
    return false
}

private fun isHostCharacter(c: Char) = c.isLetterOrDigit() || c == '-'

private const val SEPARATOR = " - "

/** The starts of a web address that tell it as one whatever the station. */
private val ADDRESS_STARTS = listOf("http://", "https://", "www.")

/** A word of a station's name shorter than this, in letters and digits, does not tell it. */
private const val SURE_WORD_LENGTH = 4
