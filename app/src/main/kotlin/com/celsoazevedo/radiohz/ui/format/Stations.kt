package com.celsoazevedo.radiohz.ui.format

import android.content.res.Resources
import android.icu.util.ULocale
import androidx.annotation.StringRes
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.validation.plainText
import com.celsoazevedo.radiohz.playback.StreamCodec
import com.celsoazevedo.radiohz.playback.StreamFormat
import java.text.NumberFormat
import java.util.Locale

/**
 * Separates the parts of a line in the app, as [locale] shows them: a middle dot, "Bristol · jazz ·
 * swing" (docs/text.md); in the Arabic script, whose zero "٠" a middle dot reads as, a bullet, "ملف
 * واحد • ٤٠ ث".
 */
fun separator(locale: Locale): String {
    val script = ULocale.addLikelySubtags(ULocale.forLocale(locale)).script
    return if (script == ARABIC_SCRIPT) " • " else " · "
}

private const val ARABIC_SCRIPT = "Arab"

/** How many tags a station's line shows after its place. */
private const val TAGS_SHOWN = 2

/**
 * The station's place (docs/data.md, untidy data): its state, if it has one that is not just its
 * country's name; otherwise its country, named in [locale]; otherwise empty.
 */
fun place(station: Station, locale: Locale): String =
    if (
        station.state.isNotBlank() &&
            plainText(station.state) !in countryNames(station.countryCode, locale)
    ) {
        station.state
    } else {
        countryName(Country(station.countryCode), locale)
    }

/**
 * The second line of a station row: the place, then the first tags, joined by [separator]: "Bristol
 * · jazz · swing". Tags that are empty, made only of symbols, or the same as the place or the
 * country are left out (docs/data.md, untidy data). Empty when there is neither. Each part is
 * [isolated] in [locale], so that the line keeps its parts in order and reads in the phone's
 * direction whatever their scripts.
 */
fun placeAndTags(station: Station, locale: Locale): String {
    val place = place(station, locale)
    val skip = countryNames(station.countryCode, locale) + plainText(place)
    val tags =
        station.tags
            .split(',')
            .map { it.trim() }
            .filter { tag -> tag.any(Char::isLetterOrDigit) && plainText(tag) !in skip }
            .distinctBy(::plainText)
            .take(TAGS_SHOWN)
    return (listOf(place).filter { it.isNotEmpty() } + tags).joinToString(separator(locale)) {
        isolated(it, locale)
    }
}

/**
 * The line under a field the user edited: its [value] as the station's [source], radio-browser or
 * the Icecast directory, has it ("Radio Browser: Harbour Jazz"), or that it has none, on the Edit
 * station page and in Station details. A station the user added has no edits.
 */
fun sourcesValue(
    resources: Resources,
    source: StationSource,
    value: String,
    locale: Locale,
): String {
    val icecast = source == StationSource.Icecast
    return if (value.isEmpty()) {
        resources.getString(
            if (icecast) R.string.edited_icecast_none else R.string.edited_radio_browser_none,
        )
    } else {
        resources.getString(
            if (icecast) R.string.edited_icecast_value else R.string.edited_radio_browser_value,
            isolated(value, locale),
        )
    }
}

/**
 * The label of where a saved station came from, "Your station" or "Icecast", for its row in the
 * search results; null for radio-browser's stations, which show none (docs/features/stations.md,
 * station row).
 */
fun sourceLabel(resources: Resources, station: Station): String? =
    when (station.source) {
        StationSource.RadioBrowser -> null
        StationSource.Own -> resources.getString(R.string.station_source_own)
        StationSource.Icecast -> resources.getString(R.string.station_source_icecast)
    }

/**
 * The format label: "MP3", "AAC+"; the audio part of a pair such as "AAC,H.264"; null when the
 * format is empty or unknown, so the label is hidden.
 */
fun formatLabel(codec: String): String? =
    codec.substringBefore(',').trim().takeUnless { it.isEmpty() || it.equals("UNKNOWN", true) }

/**
 * The bitrate label, "128 kbps", or null when the bitrate is unknown (0). Values of 8,000 and above
 * are bits per second.
 */
fun bitrateLabel(resources: Resources, bitrate: Int): String? =
    kbpsLabel(resources, if (bitrate >= 8000) bitrate / 1000 else bitrate)

/** "128 kbps" for [kbps] kilobits per second, or null when it is not known (0). */
private fun kbpsLabel(resources: Resources, kbps: Int): String? {
    if (kbps <= 0) return null
    val number = NumberFormat.getIntegerInstance(resources.locale)
    return resources.getString(R.string.bitrate, number.format(kbps))
}

/** radio-browser's `codec` for HE-AAC. */
private const val LISTED_HE_AAC = "AAC+"

/**
 * The label of the format the player reads from the stream: "MP3", "AAC", "AAC+", "Ogg", "Opus",
 * "FLAC". A stream that says it is AAC-LC may be HE-AAC that signals its extra layer only inside
 * the audio, so it is "AAC+" where the station's [listed] format, radio-browser's, says so, and
 * "AAC" otherwise.
 */
private fun streamFormatLabel(resources: Resources, codec: StreamCodec, listed: String): String =
    resources.getString(
        when (codec) {
            StreamCodec.Mp3 -> R.string.format_mp3
            StreamCodec.Aac ->
                if (formatLabel(listed).equals(LISTED_HE_AAC, ignoreCase = true)) {
                    R.string.format_aac_plus
                } else {
                    R.string.format_aac
                }
            StreamCodec.AacPlus -> R.string.format_aac_plus
            StreamCodec.Vorbis -> R.string.format_ogg
            StreamCodec.Opus -> R.string.format_opus
            StreamCodec.Flac -> R.string.format_flac
        },
    )

/**
 * The format and the bitrate in one line, as the player shows them: "AAC 128 kbps", one string that
 * translators can order, with the format [isolated]; whichever is known when one is not; null when
 * neither is. Once the player has read the [stream]'s format, the format is the stream's, where the
 * app has a label for it, and the bitrate the stream's, where it declares one; otherwise each is
 * the station's, as radio-browser lists it (docs/features/player.md, what it shows).
 */
fun formatAndBitrate(resources: Resources, station: Station, stream: StreamFormat?): String? {
    val format =
        stream?.codec?.let { streamFormatLabel(resources, it, station.codec) }
            ?: formatLabel(station.codec)
    // The stream's bitrate is always in bits per second, whatever its size.
    val streamKbps = (stream?.bitrate ?: 0) / 1000
    val bitrate =
        if (streamKbps > 0) kbpsLabel(resources, streamKbps)
        else bitrateLabel(resources, station.bitrate)
    return if (format != null && bitrate != null) {
        val locale = resources.locale
        resources.getString(R.string.format_and_bitrate, isolated(format, locale), bitrate)
    } else {
        format ?: bitrate
    }
}

/**
 * A station's details as the player shows them under its name: "Washington · AAC 128 kbps", its
 * [place], then its [formatAndBitrate], the [stream]'s once the player has read it, joined by
 * [separator], a part that is not known left out; empty when neither is. Each part is [isolated],
 * as in the station row's line. The media session shows the same while no song is known
 * (docs/playback.md, notification and lock screen).
 */
fun stationDetails(resources: Resources, station: Station, stream: StreamFormat?): String {
    val locale = resources.locale
    return listOf(place(station, locale), formatAndBitrate(resources, station, stream).orEmpty())
        .filter { it.isNotEmpty() }
        .joinToString(separator(locale)) { isolated(it, locale) }
}

/**
 * A song as one line, "Artist · Title", or the station's text when it could not be split into
 * artist and title. The artist and the title are each [isolated], so that the line reads in the
 * phone's direction whatever their scripts.
 */
fun songLine(resources: Resources, song: Song): String =
    if (song.artist != null && song.title != null) {
        val locale = resources.locale
        resources.getString(
            R.string.song_artist_title,
            isolated(song.artist, locale),
            isolated(song.title, locale),
        )
    } else {
        song.text
    }

/**
 * The title [song] is shown and named by: its title, or the station's text when it was not split.
 */
fun songTitle(song: Song): String = song.title ?: song.text

/**
 * The text the copy button puts on the clipboard for [song] (docs/features/history.md, copying):
 * "Title - Artist" with a plain hyphen, or the station's own text when it could not be split. It is
 * the song's name, not text in the app, so it is the same in every language.
 */
fun copyText(song: Song): String =
    if (song.artist != null && song.title != null) "${song.title} - ${song.artist}" else song.text

/** The country's name in [locale] and in English, compared without case and accents. */
private fun countryNames(code: String, locale: Locale): Set<String> =
    setOf(
        plainText(countryName(Country(code), locale)),
        plainText(countryName(Country(code), Locale.ENGLISH)),
    ) - ""

/**
 * The name of a recording's format, as the player names formats; also what a Cast device is sent.
 */
@get:StringRes
val RecordingFormat.label: Int
    get() =
        when (this) {
            RecordingFormat.Mp3 -> R.string.format_mp3
            RecordingFormat.Aac -> R.string.format_aac
            RecordingFormat.Opus -> R.string.format_opus
            RecordingFormat.Vorbis -> R.string.format_vorbis
            RecordingFormat.Flac -> R.string.format_flac
        }
