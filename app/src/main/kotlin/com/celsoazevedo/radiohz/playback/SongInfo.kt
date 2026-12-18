package com.celsoazevedo.radiohz.playback

import android.util.Xml
import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import java.io.StringReader
import org.xmlpull.v1.XmlPullParser

/**
 * The song information in one piece of timed metadata from the stream, checked and capped as text
 * from the network: from ICY (`StreamTitle`), or from ID3 in HLS (`TPE1`, the artist, and `TIT2`,
 * the title). A value that is markup ([isMarkup]) gives only the song it holds ([xmlSong]), and is
 * otherwise not song information. An empty string when the station sent song information with no
 * text in it, and null when the metadata holds none, such as an HLS timestamp.
 */
@OptIn(UnstableApi::class)
internal fun songText(metadata: Metadata): String? {
    var text: String? = null
    var artist: String? = null
    var title: String? = null
    for (index in 0 until metadata.length()) {
        when (val entry = metadata.get(index)) {
            is IcyInfo -> entry.title?.let(::songValue)?.let { text = it }
            is TextInformationFrame ->
                when (entry.id) {
                    "TPE1" -> artist = entry.values.firstOrNull()?.let(::songValue)
                    "TIT2" -> title = entry.values.firstOrNull()?.let(::songValue)
                }
        }
    }
    if (artist != null || title != null) text = joined(artist, title)
    return text?.let { cleanText(it, TextCap.Song) }
}

/** [value] itself, or for markup the song it holds, or null when it holds none. */
private fun songValue(value: String): String? = if (isMarkup(value)) xmlSong(value) else value

/** An artist and a title, each cleaned, joined into one text, "Artist - Title". */
private fun joined(artist: String?, title: String?): String =
    listOf(artist, title)
        .map { cleanText(it, TextCap.Song) }
        .filter { it.isNotEmpty() }
        .joinToString(SEPARATOR)

/**
 * Whether [value] is markup, an XML document or fragment, which some stations send in place of the
 * song: it begins with `<` and ends with `>`, white space aside. It reads [value] from each end
 * only as far as the first character that is not white space.
 */
private fun isMarkup(value: String): Boolean =
    value.firstOrNull { !it.isWhitespace() } == '<' &&
        value.lastOrNull { !it.isWhitespace() } == '>'

/**
 * The song in [value], markup that may be the XML document of the Dalet playout system, which Bauer
 * Media's Portuguese stations send in place of the song: the text of `DB_DALET_ARTIST_NAME` and
 * `DB_DALET_TITLE_NAME`, or of `DB_LEAD_ARTIST_NAME` and `DB_SONG_NAME` when either is missing or
 * blank, joined as ID3's artist and title are. Null when that holds no text, or when the document
 * does not parse as far as it is read. The document is untrusted: only as much of it is parsed as a
 * title is read for its cap ([TextCap.readLength]), parsing stops once the first pair has text, and
 * no document type declaration is processed, which Android's parser does unless told not to, so no
 * entity one declares is expanded and a reference to one does not parse.
 */
private fun xmlSong(value: String): String? {
    val fields = mutableMapOf<String, String>()
    try {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(StringReader(value.take(TextCap.Song.readLength)))
        while (!fields.hasText(DALET) && parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name in DALET + LEAD) {
                fields[parser.name] = parser.nextText()
            }
        }
    } catch (_: Exception) {
        // Whatever the parser's error, a document that does not parse holds no song.
        return null
    }
    val (artist, title) = if (fields.hasText(DALET)) DALET else LEAD
    return joined(fields[artist], fields[title]).ifEmpty { null }
}

private fun Map<String, String>.hasText(names: List<String>) = names.all {
    !get(it).isNullOrBlank()
}

/** The Dalet document's artist and title, then the two it falls back to. */
private val DALET = listOf("DB_DALET_ARTIST_NAME", "DB_DALET_TITLE_NAME")
private val LEAD = listOf("DB_LEAD_ARTIST_NAME", "DB_SONG_NAME")

/** How ID3's artist and title are joined into one text, "Artist - Title" (docs/playback.md). */
private const val SEPARATOR = " - "
