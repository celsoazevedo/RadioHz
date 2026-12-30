package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import com.celsoazevedo.radiohz.data.image.MAX_LOGO_SIDE
import com.celsoazevedo.radiohz.data.image.isSongArtworkDocument
import com.celsoazevedo.radiohz.data.validation.MAX_ADDRESS_LENGTH
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * The address one piece of timed metadata from the stream gives for the picture of the song on air,
 * as the station sent it, or null when it gives none. docs/playback.md, song artwork, lists the
 * forms read and what is rejected: from ICY, `StreamUrl` and iHeart's fields in `StreamTitle`; from
 * ID3 in HLS, `WXXX` links, one or in several sizes, and the JSON of two Italian groups. The
 * metadata is untrusted: only its first frames are read ([firstFrames]), no more of a text than of
 * a title for its cap ([TextCap.readLength]), and what cannot be read gives no address.
 */
@OptIn(UnstableApi::class)
internal fun songArtworkAddress(metadata: Metadata): String? {
    val frames = firstFrames(metadata)
    if (saysNoSong(frames)) return null
    return sizedPicture(frames.filterIsInstance<UrlLinkFrame>())
        ?: frames.firstNotNullOfOrNull { frame ->
            when (frame) {
                is IcyInfo -> icyPicture(frame)
                is UrlLinkFrame ->
                    when {
                        frame.description != LINK -> null
                        hasFields(frame.url) -> pictureField(frame.url)
                        else -> linkedPicture(frame.url)
                    }
                is TextInformationFrame -> jsonPicture(frame)
                else -> null
            }
        }
}

/**
 * The picture among [links] whose description names its width, as `artworkURL_640x` or
 * `artworkURL_600x600`: the widest of at most [MAX_LOGO_SIDE] pixels, the side pictures are shrunk
 * to, or the narrowest when every one is wider.
 */
@OptIn(UnstableApi::class)
private fun sizedPicture(links: List<UrlLinkFrame>): String? {
    val pictures = links.mapNotNull { link ->
        val width = SIZED_LINK.matchEntire(link.description.orEmpty())?.groupValues?.get(1)
        width?.let { picture(link.url, named = false)?.to(it.toInt()) }
    }
    val fitting = pictures.filter { (_, width) -> width <= MAX_LOGO_SIDE }
    return (fitting.maxByOrNull { it.second } ?: pictures.minByOrNull { it.second })?.first
}

/**
 * The picture beside or in the title of [icy]: at its link, or in the fields of an item of iHeart's
 * stations ([iHeartItem]). One that is no song gives none, though it may name a programme's logo.
 */
@OptIn(UnstableApi::class)
private fun icyPicture(icy: IcyInfo): String? {
    val title = icy.title.orEmpty()
    val item = iHeartItem(cleanText(decoded(title), TextCap.Song))
    if (item?.isSong == false) return null
    return item?.let { pictureField(title) } ?: icy.url?.let(::linkedPicture)
}

/**
 * Whether [link] is iHeart's fields, as an HLS stream has beside the title of an item, and so is no
 * address: their picture is the one named for it ([pictureField]), or none.
 */
private fun hasFields(link: String): Boolean {
    val start = link.take(TextCap.Song.readLength)
    return listOf("song_spot", PICTURE_FIELD).any { quotedField(start, it) != null }
}

/** The picture named by iHeart's field for it among the fields in [text]. */
private fun pictureField(text: String): String? =
    quotedField(text.take(TextCap.Song.readLength), PICTURE_FIELD)?.let {
        picture(it, named = true)
    }

/**
 * The picture at [link], an ICY `StreamUrl` or the `WXXX` link an HLS stream made from an ICY one
 * has in its place: the address of a document that names the picture, for the logo store to read
 * ([isSongArtworkDocument]); the picture's own address; or else the first picture's address in a
 * field named for the song's picture ([isNamedForPicture]) among those of a query,
 * `picture=https%3A%2F%2F...&title=...`, alone or after an address, which is then never used
 * itself.
 */
private fun linkedPicture(link: String): String? =
    link.trim().takeIf { isSongArtworkDocument(addressOrNull(link)?.toString().orEmpty()) }
        ?: picture(link, named = false)
        ?: addressesIn(if (isWeb(link)) link.substringAfter('?', "") else link)
            .filter { (name, _) -> isNamedForPicture(name) }
            .firstNotNullOfOrNull { (_, address) -> picture(address, named = false) }

/** The fields of [query] whose values begin as web addresses do, each with its name, decoded. */
private fun addressesIn(query: String): List<Pair<String, String>> {
    if (query.length > MAX_ADDRESS_LENGTH) return emptyList()
    val fields = NO_ADDRESS.newBuilder().encodedQuery(query).build()
    return (0 until fields.querySize).mapNotNull { index ->
        val value = fields.queryParameterValue(index)?.takeIf(::isWeb)
        value?.let { fields.queryParameterName(index) to it }
    }
}

/**
 * Whether the [name] of a field says that it holds the song's picture: one of its words does, as in
 * `WWW_ALBUM_ART` and `coverUrl`. A picture in any other field, such as `og_image`, `logo` or an
 * advert's `creative`, may be of anything.
 */
private fun isNamedForPicture(name: String): Boolean =
    name.split(BETWEEN_WORDS).any { it.lowercase() in PICTURE_WORDS }

/**
 * [text] as a web address, or null. Parsing what is not one costs an exception, so what does not
 * begin as one is told first: stations send many other things in the same places.
 */
private fun addressOrNull(text: String): HttpUrl? =
    if (isWeb(text)) webAddressOrNull(text) else null

private fun isWeb(text: String): Boolean {
    val start = text.trimStart()
    return WEB_SCHEMES.any { start.startsWith(it, ignoreCase = true) }
}

/**
 * The picture in [frame], the JSON two groups send with each item: RTL 102.5's, in the frame
 * `TEXT`, and RDS's, described `JSI3`. Only the picture of a song counts: both send presenters and
 * station pictures beside it or between songs.
 */
@OptIn(UnstableApi::class)
private fun jsonPicture(frame: TextInformationFrame): String? {
    val text = frame.values.firstOrNull() ?: return null
    val cover =
        when {
            frame.id == "TEXT" ->
                fromJson<RtlDocument>(text)?.songInfo?.present?.takeIf { it.type == "Music" }?.cover
            frame.id == "TXXX" && frame.description == "JSI3" ->
                fromJson<RdsItem>(text)?.takeIf { it.type == "song" }?.cover
            else -> null
        }
    return cover?.let { picture(it, named = true) }
}

private inline fun <reified T> fromJson(text: String): T? {
    if (text.length > TextCap.Song.readLength) return null
    // Text that is no JSON object costs an exception to parse, and most text is none.
    if (!text.trimStart().startsWith('{')) return null
    return try {
        JSON.decodeFromString<T>(text)
    } catch (_: IllegalArgumentException) {
        // JSON that is not the group's names no picture.
        null
    }
}

/**
 * [address] if it can be the song's picture, or null: a web address that does not name a station's
 * logo or a stand-in for a missing picture ([NOT_THE_SONGS]), in its path or in the path of an
 * address in its query, as a server that resizes pictures has. Unless the field it came in is
 * [named] for a picture, its path must also end as a picture's file name does: stations send their
 * website, an advert's address and more in the same fields.
 */
private fun picture(address: String, named: Boolean): String? {
    val url = addressOrNull(address) ?: return null
    if (!named && PICTURE_ENDINGS.none { url.encodedPath.endsWith(it, ignoreCase = true) }) {
        return null
    }
    val inQuery =
        url.encodedQuery?.let(::addressesIn).orEmpty().mapNotNull { addressOrNull(it.second) }
    if ((inQuery + url).any { NOT_THE_SONGS.containsMatchIn(it.encodedPath) }) return null
    return address.trim()
}

@Serializable private class RtlDocument(val songInfo: RtlSongInfo? = null)

@Serializable private class RtlSongInfo(val present: RtlItem? = null)

@Serializable
private class RtlItem(
    @SerialName("class") val type: String? = null,
    @SerialName("mus_sng_itunescoverbig") val cover: String? = null,
)

@Serializable private class RdsItem(val type: String? = null, val cover: String? = null)

private val JSON = Json { ignoreUnknownKeys = true }

/** The description of a `WXXX` link that holds what the station's ICY stream has as `StreamUrl`. */
private const val LINK = "URL"

/** The description of a link to a picture of a given width, as Sonos documents it for HLS. */
private val SIZED_LINK = Regex("artworkURL_([0-9]{1,5})x[0-9]*")

/** iHeart's field for the picture. */
private const val PICTURE_FIELD = "amgArtworkURL"

/** Where one word of a field's name ends and the next begins. */
private val BETWEEN_WORDS = Regex("[^A-Za-z0-9]+|(?<=[a-z0-9])(?=[A-Z])")

/** The words that name a song's picture. */
private val PICTURE_WORDS = setOf("art", "artwork", "cover", "coverart", "albumart", "picture")

/** What a file's name may hold beside a word for no picture and still name nothing else. */
private const val PICTURE_WORD =
    "album|art(?:work)?|available|cover|image|img|photo|pic(?:ture)?|player|thumb(?:nail)?"

/** What stands between two words of a file's name in a path, if anything does. */
private const val GAP = "(?:[._-]|%20)*"

/**
 * A path with a part named `logo` or `logos`, or whose file's name, before its ending, is only
 * words for a picture that is missing, run together or not: `default.jpg`, `no_cover_image.png`,
 * `Default-PlayerAlbumArt.png`. A name with any other word may be a song's: `blank-space.jpg`.
 */
private val NOT_THE_SONGS =
    Regex(
        "/logos?(?:[/._-]|$)" +
            "|/(?:(?:$PICTURE_WORD)$GAP)*" +
            "(?:blank|default|missing|placeholder|unknown|no$GAP(?:$PICTURE_WORD))" +
            "(?:$GAP(?:$PICTURE_WORD))*(?:\\.[^./]*)?$",
        RegexOption.IGNORE_CASE,
    )

private val WEB_SCHEMES = listOf("http://", "https://")
private val PICTURE_ENDINGS = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif")

/** An address to read fields with, as the query of; it is never used. */
private val NO_ADDRESS = "http://localhost/".toHttpUrl()
