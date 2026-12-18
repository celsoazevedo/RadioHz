package com.celsoazevedo.radiohz.ui.format

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.streamFormatOf
import com.celsoazevedo.radiohz.testing.SampleData
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/features/player.md, item 3: the line under a playing station's name once the player has read
 * the stream's format. The format is the stream's, where the app has a label for it, the bitrate
 * the stream's, where it declares one, and otherwise radio-browser's; AAC that may be HE-AAC
 * signalled implicitly keeps radio-browser's "AAC+". Each stream's format is built as Media3 builds
 * it for that kind of stream (Media3 1.11.1), and read by the player's own [streamFormatOf].
 *
 * The listings: Harbour Jazz "Bristol · MP3 128 kbps", Meadow Talk "Ireland · AAC 64 kbps", Nowhere
 * Pop "AAC+ 48 kbps", Riverside Classical "Porto" (`UNKNOWN`, 0).
 */
@RunWith(AndroidJUnit4::class)
class StreamDetailsTest {
    private val resources: Resources =
        ApplicationProvider.getApplicationContext<Context>().let { context ->
            val configuration =
                Configuration(context.resources.configuration).apply { setLocale(Locale.UK) }
            context.createConfigurationContext(configuration).resources
        }

    private fun details(station: Station, format: Format) =
        stationDetails(resources, station, streamFormatOf(format))

    private fun audio(mimeType: String) = Format.Builder().setSampleMimeType(mimeType)

    /** MP3, as `Mp3Extractor` reports it, with no bitrate where the stream sends ICY headers. */
    private fun mp3() = audio(MimeTypes.AUDIO_MPEG).setSampleRate(44_100)

    /**
     * AAC in ADTS, as `AdtsReader` reports it: always AAC-LC (`mp4a.40.2`), at the rate the header
     * gives, which for HE-AAC is its core's, half the rate it plays at.
     */
    private fun adts(sampleRate: Int) =
        audio(MimeTypes.AUDIO_AAC).setCodecs("mp4a.40.2").setSampleRate(sampleRate)

    @Test
    fun mp3WithIcyBitrate() {
        // ProgressiveMediaPeriod gives the track the ICY header's icy-br as its average bitrate.
        assertEquals(
            "Bristol · MP3 192 kbps",
            details(SampleData.harbourJazz, mp3().setAverageBitrate(192_000).build()),
        )
    }

    @Test
    fun mp3WithoutIcyBitrateKeepsTheListedBitrate() {
        assertEquals("Bristol · MP3 128 kbps", details(SampleData.harbourJazz, mp3().build()))
        assertEquals("Porto · MP3", details(SampleData.riversideClassical, mp3().build()))
    }

    @Test
    fun aacLcWhereTheListingSaysMp3() {
        assertEquals(
            "Bristol · AAC 128 kbps",
            details(SampleData.harbourJazz, adts(44_100).build()),
        )
    }

    /**
     * HE-AAC signalled implicitly: the stream says AAC-LC, at 22,050 Hz. Where radio-browser says
     * "AAC+" it stays "AAC+"; where it says anything else, "AAC".
     */
    @Test
    fun heAacSignalledImplicitlyKeepsTheListedAacPlus() {
        assertEquals("AAC+ 48 kbps", details(SampleData.nowherePop, adts(22_050).build()))
        assertEquals(
            "AAC+ 64 kbps",
            details(SampleData.nowherePop, adts(22_050).setAverageBitrate(64_000).build()),
        )
        assertEquals(
            "AAC+ 48 kbps",
            details(SampleData.nowherePop.copy(codec = "aac+"), adts(22_050).build()),
        )
    }

    @Test
    fun heAacSignalledImplicitlyIsAacWhereTheListingSaysAac() {
        assertEquals("Ireland · AAC 64 kbps", details(SampleData.meadowTalk, adts(22_050).build()))
        assertEquals(
            "Bristol · AAC 128 kbps",
            details(SampleData.harbourJazz, adts(22_050).build()),
        )
    }

    /** HE-AAC that says so, as an MP4 or LATM AudioSpecificConfig does (`AacUtil`). */
    @Test
    fun heAacSignalledExplicitlyIsAacPlus() {
        val heV1 = audio(MimeTypes.AUDIO_AAC).setCodecs("mp4a.40.5").setSampleRate(44_100).build()
        val heV2 = audio(MimeTypes.AUDIO_AAC).setCodecs("mp4a.40.29").setSampleRate(44_100).build()
        assertEquals("Ireland · AAC+ 64 kbps", details(SampleData.meadowTalk, heV1))
        assertEquals("Ireland · AAC+ 64 kbps", details(SampleData.meadowTalk, heV2))
    }

    /**
     * HLS: the variant's BANDWIDTH is the track's peak bitrate and AVERAGE-BANDWIDTH its average
     * (`HlsPlaylistParser`); the average is shown where both are declared.
     */
    @Test
    fun hlsWithADeclaredBandwidth() {
        assertEquals(
            "Porto · AAC 140 kbps",
            details(SampleData.riversideClassical, adts(44_100).setPeakBitrate(140_000).build()),
        )
        assertEquals(
            "Porto · AAC 128 kbps",
            details(
                SampleData.riversideClassical,
                adts(44_100).setPeakBitrate(140_000).setAverageBitrate(128_000).build(),
            ),
        )
    }

    @Test
    fun oggOpusAndFlac() {
        val station = SampleData.harbourJazz
        assertEquals(
            "Bristol · Opus 128 kbps",
            details(station, audio(MimeTypes.AUDIO_OPUS).build()),
        )
        assertEquals(
            "Bristol · Ogg 128 kbps",
            details(station, audio(MimeTypes.AUDIO_VORBIS).build()),
        )
        assertEquals(
            "Bristol · FLAC 128 kbps",
            details(station, audio(MimeTypes.AUDIO_FLAC).build()),
        )
    }

    @Test
    fun noBitrateAnywhereShowsTheFormatAlone() {
        val noPlace = SampleData.riversideClassical.copy(state = "", countryCode = "")
        assertEquals("Opus", details(noPlace, audio(MimeTypes.AUDIO_OPUS).build()))
        assertEquals("Porto · AAC", details(SampleData.riversideClassical, adts(44_100).build()))
    }

    @Test
    fun aListingWithoutAFormatTakesTheStreams() {
        assertEquals(
            "Bristol · MP3 128 kbps",
            details(SampleData.harbourJazz.copy(codec = ""), mp3().build()),
        )
        assertEquals(
            "Porto · AAC 96 kbps",
            details(SampleData.riversideClassical, adts(44_100).setAverageBitrate(96_000).build()),
        )
    }

    /**
     * A format the app has no label for, MPEG Layer II or xHE-AAC, keeps radio-browser's format,
     * with the stream's bitrate where it declares one.
     */
    @Test
    fun aFormatWithoutALabelKeepsTheListedFormat() {
        val mp2 = audio(MimeTypes.AUDIO_MPEG_L2).setAverageBitrate(192_000).build()
        val xhe = audio(MimeTypes.AUDIO_AAC).setCodecs("mp4a.40.42").build()
        assertEquals("Bristol · MP3 192 kbps", details(SampleData.harbourJazz, mp2))
        assertEquals("AAC+ 48 kbps", details(SampleData.nowherePop, xhe))
        assertEquals(
            "Porto",
            details(SampleData.riversideClassical, audio(MimeTypes.AUDIO_AC3).build()),
        )
    }

    /** A stream's bitrate is always in bits per second, however small. */
    @Test
    fun aSmallStreamBitrateIsInBitsPerSecond() {
        assertEquals(
            "Porto · MP3 6 kbps",
            details(SampleData.riversideClassical, mp3().setAverageBitrate(6_000).build()),
        )
    }

    /** Before the player has read the stream's format, the listing, as in a station list. */
    @Test
    fun beforeTheFormatIsKnownTheListing() {
        assertEquals(
            "Bristol · MP3 128 kbps",
            stationDetails(resources, SampleData.harbourJazz, null),
        )
    }
}
