package com.celsoazevedo.radiohz.data.image

import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl

/**
 * Whether [address], which a station sent for the song on air, is not a picture but the short
 * document that names one (docs/data.md, song artwork): Bauer Media's stations send the address of
 * a document on Bauer's own server, one for each song. Only that server, over `https`, with a path
 * that ends in `/eventdata/` and the song's number, counts; the address a station sends between
 * songs, which ends in `-1`, does not. [address] is in canonical form, as
 * [com.celsoazevedo.radiohz.data.validation.webAddress] gives it: another spelling of the same
 * address is not known for one.
 */
fun isSongArtworkDocument(address: String): Boolean = DOCUMENT.matches(address)

/**
 * The address of the picture the document [json] names, or null when it names none: it is not such
 * a document, it is not about a song, or its picture is no web address, the image that stands for a
 * missing picture, or another document, so that none leads to the next. The address is as untrusted
 * as one the stream sends: the logo client checks where it leads.
 */
internal fun pictureNamedIn(json: ByteArray): HttpUrl? {
    val event =
        try {
            JSON.decodeFromString<SongEvent>(json.decodeToString())
        } catch (_: IllegalArgumentException) {
            // What kotlinx.serialization throws for text that is not JSON, or not of this shape.
            return null
        }
    if (event.eventType != "Song") return null
    return webAddressOrNull(event.eventImageUrl)?.takeUnless {
        it.encodedPath.endsWith(NO_PICTURE) || isSongArtworkDocument(it.toString())
    }
}

/** What the app reads of a document; the rest is ignored. */
@Serializable
private data class SongEvent(val eventType: String? = null, val eventImageUrl: String? = null)

private val JSON = Json { ignoreUnknownKeys = true }

/**
 * Whether [address], as a station sent it, is on the server that holds those documents, whatever it
 * is the address of: what tells a Bauer Media station's metadata from another's. It is told by its
 * canonical form, as a document's address is, so that both say the same of every spelling. Nothing
 * is requested to tell.
 */
fun isOnSongArtworkDocumentServer(address: String): Boolean =
    webAddressOrNull(address)?.toString().orEmpty().startsWith(SERVER)

/** Bauer Media's server for what its stations play: the one place that names it. */
private const val SERVER = "https://listenapi.planetradio.co.uk/"

private val DOCUMENT = Regex(Regex.escape(SERVER) + """[A-Za-z0-9./_-]*/eventdata/[0-9]+""")

/** How the path of the image that Bauer gives for a song without a picture ends. */
private const val NO_PICTURE = "/tracks/0.jpg"
