package com.celsoazevedo.radiohz.playback

import android.util.Xml
import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import com.celsoazevedo.radiohz.data.image.isOnSongArtworkDocumentServer
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import java.io.StringReader
import org.xmlpull.v1.XmlPullParser

/**
 * The song information in one piece of timed metadata from the stream, checked and capped as text
 * from the network: from ICY (`StreamTitle`), or from ID3 in HLS (`TPE1`, the artist, and `TIT2`,
 * the title, or `TIT1` when the tag has neither). A value that is markup ([isMarkup]) gives only
 * the song it holds ([xmlSong]), and is otherwise not song information. What is not a song's but
 * the station software's is taken off or read ([plainSong]). An empty string when the station sent
 * song information with no text in it, or something in its place that is not a song, such as an
 * advert's marker; null when the metadata holds none, such as an HLS timestamp. Only the first
 * frames of a tag are read ([firstFrames]).
 */
@OptIn(UnstableApi::class)
internal fun songText(metadata: Metadata): String? {
    val frames = firstFrames(metadata)
    val icy = frames.filterIsInstance<IcyInfo>().lastOrNull()
    val artist = textOf(frames, "TPE1")
    val title = textOf(frames, "TIT2")
    val text =
        if (artist != null || title != null) {
            val values = listOfNotNull(artist, title).mapNotNull(::songValue)
            if (values.isEmpty()) null else joined(values)
        } else {
            (textOf(frames, "TIT1") ?: icy?.title)?.let(::songValue)
        }
    return when {
        text == null -> null
        saysNoSong(frames) -> ""
        else -> plainSong(text, titleComesFirst = icy != null && isBauer(icy))
    }
}

/**
 * The first frames of a tag, or the one entry of an ICY block, as [metadata] holds them: all of
 * them that are read ([MAX_FRAMES]).
 */
@OptIn(UnstableApi::class)
internal fun firstFrames(metadata: Metadata): List<Metadata.Entry> =
    (0 until minOf(metadata.length(), MAX_FRAMES)).map(metadata::get)

/**
 * How many frames of a tag are read, from its first. The largest tags stations send have 17; one
 * made to be slow to read may hold a million.
 */
internal const val MAX_FRAMES = 64

/** The text of the last frame [id] with one in an ID3 tag's [frames], or null. */
@OptIn(UnstableApi::class)
private fun textOf(frames: List<Metadata.Entry>, id: String): String? =
    frames
        .filterIsInstance<TextInformationFrame>()
        .lastOrNull { it.id == id && it.values.any() }
        ?.values
        ?.first()

/**
 * Whether [frames] beside the title in an ID3 tag say that no song is on air, so that the tag gives
 * neither a song nor a picture: Triton Digital's text named `cue_type`, which is `ad` for an
 * advert, and `song_spot` in iHeart's fields, a link or a text ([isIHeartSong]).
 */
@OptIn(UnstableApi::class)
internal fun saysNoSong(frames: List<Metadata.Entry>): Boolean {
    val texts = frames.filterIsInstance<TextInformationFrame>().filter { it.id == "TXXX" }
    if (texts.any { it.description == "cue_type" && it.values.firstOrNull() == "ad" }) return true
    val links = frames.filterIsInstance<UrlLinkFrame>().filter { it.id == "WXXX" }
    val spot =
        (links.map { it.url } + texts.mapNotNull { it.values.firstOrNull() }).firstNotNullOfOrNull {
            quotedField(it.take(TextCap.Song.readLength), "song_spot")
        }
    return spot != null && !isIHeartSong(spot, cleanText(textOf(frames, "TPE1"), TextCap.Song))
}

/** [value] decoded ([decoded]) and cleaned, or for markup the song it holds, or null for none. */
private fun songValue(value: String): String? =
    if (isMarkup(value)) xmlSong(value) else cleanText(decoded(value), TextCap.Song)

/**
 * Whether [icy] is from a Bauer Media station of its British and Nordic services, which send the
 * title before the artist: beside it they send an address on Bauer's own server, which tells them
 * and is never requested for this. A document in the title names its own artist ([xmlSong]).
 */
@OptIn(UnstableApi::class)
private fun isBauer(icy: IcyInfo): Boolean =
    icy.url?.let(::isOnSongArtworkDocumentServer) == true && icy.title?.let(::isMarkup) == false

/** An artist and a title, cleaned, joined into one text, "Artist - Title"; each may be missing. */
internal fun joined(values: List<String?>): String =
    values.map { cleanText(it, TextCap.Song) }.filter { it.isNotEmpty() }.joinToString(SEPARATOR)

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
    return joined(listOf(fields[artist], fields[title])).ifEmpty { null }
}

private fun Map<String, String>.hasText(names: List<String>) = names.all {
    !get(it).isNullOrBlank()
}

/** The Dalet document's artist and title, then the two it falls back to. */
private val DALET = listOf("DB_DALET_ARTIST_NAME", "DB_DALET_TITLE_NAME")
private val LEAD = listOf("DB_LEAD_ARTIST_NAME", "DB_SONG_NAME")

/** How ID3's artist and title are joined into one text, "Artist - Title" (docs/playback.md). */
internal const val SEPARATOR = " - "
