package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.playback.cast.CastMedia

/** A way to give a device a stream: the address, and what is said of it. */
internal class Offer(val url: String, val metadata: String)

/** A format a device says it plays: its content type, and DLNA's own name for it when given. */
internal class PlayableFormat(val contentType: String, val profile: String?)

/** The names one format goes by: devices know a stream only by the one they list. */
private val SAME_FORMATS =
    listOf(
        listOf("audio/mpeg", "audio/mp3", "audio/x-mp3", "audio/mpeg3", "audio/x-mpeg"),
        listOf("audio/aac", "audio/vnd.dlna.adts", "audio/x-aac", "audio/aacp", "audio/mp4"),
        listOf("audio/ogg", "application/ogg", "audio/x-ogg"),
        listOf("audio/flac", "audio/x-flac"),
        listOf(
            "application/x-mpegURL",
            "application/vnd.apple.mpegurl",
            "audio/x-mpegurl",
            "audio/mpegurl",
        ),
    )

/** The formats in [sink], a device's list of what it takes, as `http-get:*:audio/mpeg:*`. */
internal fun parseFormats(sink: String): List<PlayableFormat> =
    sink
        .splitToSequence(',')
        .take(MOST_FORMATS)
        .mapNotNull { entry ->
            val parts = entry.trim().split(':', limit = 4)
            if (parts.size < 3 || !parts[0].equals("http-get", ignoreCase = true)) null
            else PlayableFormat(parts[2].trim(), parts.getOrNull(3)?.let(::profileOf))
        }
        .toList()

private fun profileOf(field: String): String? =
    field
        .splitToSequence(';')
        .firstOrNull { it.startsWith("DLNA.ORG_PN=") }
        ?.substringAfter('=')
        ?.takeIf { PROFILE.matches(it) }

private val PROFILE = Regex("[A-Z0-9_]{1,40}")
private const val MOST_FORMATS = 2_000

/**
 * The ways to give [media] to a device that says it plays [formats], in the order to try them,
 * since each is refused by some: described plainly, described as DLNA has it, and not described.
 * The content type is written as the device writes it, where it lists the format at all. That it
 * lists none is no reason not to try: many lists leave out what the device plays.
 *
 * Sonos players take an endless stream as a track, and wait for its end, unless its address says
 * that it is a radio's.
 */
internal fun offersOf(
    media: CastMedia,
    formats: List<PlayableFormat>,
    sonos: Boolean,
): List<Offer> {
    val names = SAME_FORMATS.find { media.contentType in it } ?: listOf(media.contentType)
    fun listed(name: String) = formats.filter { it.contentType.equals(name, ignoreCase = true) }
    val name = names.find { listed(it).isNotEmpty() } ?: media.contentType
    val profile = listed(name).firstNotNullOfOrNull { it.profile } ?: dlnaProfileOf(name)
    val dlna = listOfNotNull(profile?.let { "DLNA.ORG_PN=$it" }, DLNA_LIVE).joinToString(";")
    val url =
        if (sonos && name in SONOS_RADIO && media.url.startsWith("http://")) {
            "x-rincon-mp3radio://" + media.url.removePrefix("http://")
        } else {
            media.url
        }
    return listOf(
        Offer(url, didl(media, url, "http-get:*:$name:*")),
        Offer(url, didl(media, url, "http-get:*:$name:$dlna")),
        Offer(url, ""),
    )
}

private val SONOS_RADIO = SAME_FORMATS[0] + SAME_FORMATS[1]

/**
 * DLNA's profile of a stream of [contentType], where the app sends one that has a profile of its
 * own: LPCM for L16, 16-bit at 44.1 or 48 kHz in one or two channels.
 */
internal fun dlnaProfileOf(contentType: String): String? = LPCM.takeIf {
    contentType.substringBefore(';').trim().equals(L16, ignoreCase = true)
}

/**
 * Whether [formats], a device's list of what it plays, has uncompressed audio and no AAC. An empty
 * list says nothing.
 */
internal fun listsPcmNotAac(formats: List<PlayableFormat>): Boolean {
    fun lists(names: List<String>) = formats.any { format ->
        val type = format.contentType.substringBefore(';').trim()
        names.any { it.equals(type, ignoreCase = true) }
    }
    return lists(PCM_FORMATS) && !lists(SAME_FORMATS[1])
}

private const val L16 = "audio/L16"
private const val LPCM = "LPCM"

/** The names of uncompressed audio, by DLNA (L16) and as WAV. */
private val PCM_FORMATS = listOf(L16, "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave")

/** That the stream cannot be sought in, and is sent as it plays. */
private const val DLNA_LIVE = "DLNA.ORG_OP=00;DLNA.ORG_FLAGS=01700000000000000000000000000000"

/** [media] as DIDL-Lite: a radio broadcast, for the device to show its name and logo. */
private fun didl(media: CastMedia, url: String, protocol: String): String {
    val logo = media.imageUrl?.let { "<upnp:albumArtURI>${xmlText(it)}</upnp:albumArtURI>" }
    return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
        "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
        "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
        "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
        "<dc:title>${xmlText(media.title)}</dc:title>" +
        "<upnp:class>object.item.audioItem.audioBroadcast</upnp:class>" +
        logo.orEmpty() +
        "<res protocolInfo=\"${xmlText(protocol)}\">${xmlText(url)}</res>" +
        "</item></DIDL-Lite>"
}
