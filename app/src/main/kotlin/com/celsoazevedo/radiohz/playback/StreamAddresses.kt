package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.fetch
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.refuses
import com.celsoazevedo.radiohz.data.validation.capped
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.playback.cast.HlsSegments
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request

/** The largest playlist read, in bytes (docs/data.md, caps and time-outs: 64 KB). */
internal const val MAX_PLAYLIST_BYTES = 64L * 1024

/** At most this many entries of a playlist are read. */
internal const val MAX_PLAYLIST_ENTRIES = 10

/** At most this many playlists in a row: a playlist may point at one more, which must not. */
internal const val MAX_PLAYLISTS = 2

/** An address Media3 can play, and whether it plays it as HLS. */
internal data class StreamAddress(val url: HttpUrl, val hls: Boolean)

/**
 * The addresses to try for [station], in order (docs/playback.md, stream addresses): its resolved
 * URL, then its plain URL, each only if it passes the address checks, and never an `http` one after
 * an `https` one.
 */
internal fun streamCandidates(station: Station): List<HttpUrl> {
    val resolved = webAddressOrNull(station.urlResolved)
    val all = listOfNotNull(resolved, webAddressOrNull(station.url)).distinct()
    return if (resolved?.isHttps == true) all.filter { it.isHttps } else all
}

/**
 * Turns a station's address into one Media3 plays. An address whose path ends in `.m3u8`, or any
 * address of a station marked HLS, is HLS. One ending in `.pls` or `.m3u` is a playlist, which is
 * fetched through [client] within the playlist caps and replaced by its first usable entry. With
 * `byType`, as for a saved station, whose address is kept as the user entered it, an address with
 * no such ending is asked for, and is a playlist when the server's content type names one
 * ([isPlaylistType]); otherwise, and without `byType`, it is played as it is.
 */
internal class StreamResolver(private val client: OkHttpClient) {
    /** Throws [IOException] when no address can be found. */
    suspend fun resolve(address: HttpUrl, hls: Boolean, byType: Boolean = false): StreamAddress =
        resolve(address, hls, byType, 0)

    private suspend fun resolve(
        address: HttpUrl,
        hls: Boolean,
        byType: Boolean,
        playlists: Int,
    ): StreamAddress {
        val path = address.encodedPath.lowercase()
        val named = path.endsWith(".pls") || path.endsWith(".m3u")
        return when {
            hls || path.endsWith(".m3u8") -> StreamAddress(address, hls = true)
            // Past the last playlist allowed, an address without a playlist's name is a stream.
            !named && (!byType || playlists == MAX_PLAYLISTS) -> StreamAddress(address, hls = false)
            playlists == MAX_PLAYLISTS -> throw IOException("Playlists nested too deep")
            else -> {
                val text = fetch(address, onlyPlaylist = !named)
                // Not a playlist by its content type: the stream itself.
                if (text == null) return StreamAddress(address, hls = false)
                // An HLS media or master playlist, whatever its name says.
                if ("#EXT-X-" in text) return StreamAddress(address, hls = true)
                val entry =
                    playlistEntries(text, address).firstOrNull()
                        ?: throw IOException("No usable entry in the playlist")
                resolve(entry, hls = false, byType, playlists + 1)
            }
        }
    }

    /**
     * What the segments of the HLS stream at [address] are, which a Cast device must be told
     * ([hlsSegmentsOf]); null when its playlists do not say or cannot be read.
     */
    suspend fun hlsSegments(address: HttpUrl): HlsSegments? =
        try {
            val text = fetch(address, onlyPlaylist = false).orEmpty()
            // A master playlist names the playlists of its variants; the first stands for all.
            val variant = if ("#EXT-X-STREAM-INF" in text) playlistEntries(text, address) else null
            hlsSegmentsOf(
                if (variant == null) text
                else variant.firstOrNull()?.let { fetch(it, onlyPlaylist = false) }.orEmpty(),
            )
        } catch (_: IOException) {
            null
        }

    /** Whether a device must not be sent to [address], by the rule for the app's own requests. */
    suspend fun refuses(address: HttpUrl): Boolean = client.refuses(address)

    /**
     * The playlist at [address] as text, failing past [MAX_PLAYLIST_BYTES]. With [onlyPlaylist],
     * null without reading the body when the response's content type names no playlist.
     * Cancellable.
     */
    private suspend fun fetch(address: HttpUrl, onlyPlaylist: Boolean): String? =
        client.fetch(Request.Builder().url(address).build()) {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
            if (onlyPlaylist && !isPlaylistType(it.body.contentType())) null
            else it.body.source().capped(MAX_PLAYLIST_BYTES).readUtf8()
        }
}

/** What the segments of the HLS media [playlist] are, by the names of their files. */
internal fun hlsSegmentsOf(playlist: String): HlsSegments? {
    val lines = playlist.lines().map { it.trim() }
    // Fragmented MP4 has its header in a file of its own.
    if (lines.any { it.startsWith("#EXT-X-MAP") }) return HlsSegments.Fmp4
    val segment = lines.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
    return when (segment.substringBefore('?').substringAfterLast('.').lowercase()) {
        "aac" -> HlsSegments.Aac
        "mp3" -> HlsSegments.Mp3
        "ts" -> HlsSegments.MpegTs
        "m4s",
        "mp4" -> HlsSegments.Fmp4
        else -> null
    }
}

/**
 * Whether [type], a response's content type, names a playlist: PLS (`audio/x-scpls` and its other
 * names) or M3U (`audio/x-mpegurl`, `application/vnd.apple.mpegurl` and their other names), which
 * includes HLS. Media types are told without case and without their parameters.
 */
internal fun isPlaylistType(type: MediaType?): Boolean =
    type != null && "${type.type}/${type.subtype}".lowercase() in PLAYLIST_TYPES

private val PLAYLIST_TYPES =
    setOf(
        "audio/x-scpls",
        "audio/scpls",
        "application/pls",
        "application/pls+xml",
        "audio/x-mpegurl",
        "audio/mpegurl",
        "audio/x-m3u",
        "audio/m3u",
        "application/x-mpegurl",
        "application/mpegurl",
        "application/vnd.apple.mpegurl",
        "application/vnd.apple.mpegurl.audio",
    )

/**
 * The first [MAX_PLAYLIST_ENTRIES] entries of a PLS or M3U playlist, read from [base], that pass
 * the address checks; relative entries are resolved against [base]. A PLS playlist starts with
 * `[playlist]` and names its entries `FileN=`; in M3U every line that is not a comment is one.
 */
internal fun playlistEntries(text: String, base: HttpUrl): List<HttpUrl> {
    val lines =
        text.removePrefix(BYTE_ORDER_MARK).lines().map { it.trim() }.filter { it.isNotEmpty() }
    val pls = lines.firstOrNull().equals("[playlist]", ignoreCase = true)
    val entries =
        if (pls) lines.mapNotNull { PLS_ENTRY.matchEntire(it)?.groupValues?.get(1)?.trim() }
        else lines.filterNot { it.startsWith("#") }
    return entries.take(MAX_PLAYLIST_ENTRIES).mapNotNull {
        base.resolve(it)?.let { url -> webAddressOrNull(url.toString()) }
    }
}

private const val BYTE_ORDER_MARK = "\uFEFF"

private val PLS_ENTRY = Regex("File\\d+=(.*)", RegexOption.IGNORE_CASE)
