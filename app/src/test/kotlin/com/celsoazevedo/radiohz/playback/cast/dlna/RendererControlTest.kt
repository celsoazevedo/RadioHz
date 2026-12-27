package com.celsoazevedo.radiohz.playback.cast.dlna

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.cast.CastMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What the app sends to renderers, and how it reads what they can do. */
@RunWith(AndroidJUnit4::class)
class RendererControlTest {
    private fun protocols(offers: List<Offer>) = offers.map { offer ->
        val item = parseDeviceXml(offer.metadata.toByteArray())
        if (item == null) "none"
        else offer.metadata.substringAfter("protocolInfo=\"").substringBefore('"')
    }

    @Test
    fun aHostileStationNameStaysText() {
        val name = "A & B </dc:title><upnp:class>x \"' \u0000\uD800\uD83D\uDCFB"
        val url = "http://radio.example/live?a=1&b=2"
        val media = CastMedia(url, "audio/mpeg", name, "http://radio.example/logo.png?x=<&y")
        val offer = offersOf(media, emptyList(), sonos = false).first()
        val request =
            soapRequest(
                "urn:x",
                "SetAVTransportURI",
                listOf("CurrentURIMetaData" to offer.metadata),
            )
        // Escaped once as metadata, and again inside the request.
        val inside = checkNotNull(parseDeviceXml(request)?.find("CurrentURIMetaData"))
        assertTrue(inside.children.isEmpty())
        val item = checkNotNull(parseDeviceXml(inside.text.toByteArray())?.find("item"))
        assertEquals(
            listOf("title", "class", "albumArtURI", "res"),
            item.children.map { it.name },
        )
        assertEquals("A & B </dc:title><upnp:class>x \"' \uD83D\uDCFB", item.find("title")?.text)
        assertEquals("object.item.audioItem.audioBroadcast", item.find("class")?.text)
        assertEquals(url, item.find("res")?.text)
    }

    @Test
    fun theFormatIsNamedAsTheDeviceNamesIt() {
        val formats =
            parseFormats(
                "http-get:*:video/mp4:*, http-get:*:audio/x-mp3:DLNA.ORG_PN=MP3;DLNA.ORG_OP=01," +
                    "rtsp-rtp-udp:*:audio/mpeg:*,http-get:*:audio/vnd.dlna.adts:" +
                    "DLNA.ORG_PN=AAC\"<bad>,,nonsense",
            )
        assertEquals(
            listOf(
                "http-get:*:audio/x-mp3:*",
                "http-get:*:audio/x-mp3:DLNA.ORG_PN=MP3;$LIVE",
                "none",
            ),
            protocols(offersOf(media("one"), formats, sonos = false)),
        )
        val aac = media("two").copy(contentType = "audio/aac")
        assertEquals(
            "http-get:*:audio/vnd.dlna.adts:$LIVE",
            protocols(offersOf(aac, formats, sonos = false))[1],
        )
        assertEquals(
            "http-get:*:audio/mpeg:*",
            protocols(offersOf(media("one"), emptyList(), sonos = false)).first(),
        )
    }

    /** L16 is named by DLNA's profile for it, LPCM, where the device's list names none. */
    @Test
    fun l16IsNamedLpcm() {
        val l16 = media("one").copy(contentType = "audio/L16;rate=48000;channels=2")
        assertEquals(
            "http-get:*:audio/L16;rate=48000;channels=2:DLNA.ORG_PN=LPCM;$LIVE",
            protocols(offersOf(l16, emptyList(), sonos = false))[1],
        )
        assertEquals(null, dlnaProfileOf("audio/wav"))
        assertEquals(null, dlnaProfileOf("audio/aac"))
    }

    /** A list with uncompressed audio and no AAC is told apart; an empty one says nothing. */
    @Test
    fun aListWithUncompressedAudioAndNoAacIsToldApart() {
        fun lists(sink: String) = listsPcmNotAac(parseFormats(sink))
        assertTrue(lists("http-get:*:audio/mpeg:*,http-get:*:audio/L16;rate=44100;channels=2:*"))
        assertTrue(lists("http-get:*:audio/x-wav:*"))
        assertFalse(lists("http-get:*:audio/L16;rate=44100;channels=2:*,http-get:*:audio/aac:*"))
        assertFalse(lists("http-get:*:audio/wav:*,http-get:*:audio/vnd.dlna.adts:*"))
        assertFalse(lists("http-get:*:audio/mpeg:*"))
        assertFalse(lists(""))
    }

    @Test
    fun aSonosPlayerIsToldThatAStationIsARadio() {
        fun url(media: CastMedia, sonos: Boolean = true) =
            offersOf(media, emptyList(), sonos).first().url
        assertEquals("x-rincon-mp3radio://radio.example/one", url(media("one")))
        assertEquals("http://radio.example/one", url(media("one"), sonos = false))
        val secure = media("one").copy(url = "https://radio.example/one")
        assertEquals("https://radio.example/one", url(secure))
        val flac = media("one").copy(contentType = "audio/flac")
        assertEquals("http://radio.example/one", url(flac))
    }

    @Test
    fun statesAreReadHoweverTheyAreWritten() {
        assertEquals(Transport.Playing, transportOf("PLAYING"))
        assertEquals(Transport.Playing, transportOf("Playing"))
        assertEquals(Transport.Moving, transportOf("LG_TRANSITIONING"))
        assertEquals(Transport.Paused, transportOf("PAUSED_PLAYBACK"))
        assertEquals(Transport.Empty, transportOf("NO_MEDIA_PRESENT"))
        assertEquals(Transport.Unknown, transportOf("CUSTOM"))
        assertFalse(Transport.Unknown.isStopped)
    }

    @Test
    fun aSmallChangeOfVolumeMovesACoarseOne() {
        assertEquals(55, volumeStep(0.55f, 0.5f, 0..100))
        // Ten steps, where the phone's buttons change by a twentieth.
        assertEquals(6, volumeStep(0.55f, 0.5f, 0..10))
        assertEquals(4, volumeStep(0.45f, 0.5f, 0..10))
        assertEquals(10, volumeStep(1f, 1f, 0..10))
        assertEquals(0, volumeStep(0f, null, 0..10))
        assertEquals(20, volumeStep(1f, 0.99f, 10..20))
    }

    private companion object {
        const val LIVE = "DLNA.ORG_OP=00;DLNA.ORG_FLAGS=01700000000000000000000000000000"
    }
}
