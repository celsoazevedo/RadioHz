package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, song artwork: metadata as stations sent it, through the whole player from a
 * local server, gives each song its picture.
 */
@RunWith(AndroidJUnit4::class)
class SongArtworkSamplesTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()

    /** Each song's text, or null, with the picture's address the state had beside it, in order. */
    private val shown = mutableListOf<Pair<String?, String?>>()

    init {
        rig.songArtwork(true)
        rig.scope.launch {
            rig.player.state.collect {
                val now = (it.song as? SongState.Known)?.song?.text to it.songArtwork
                if (shown.lastOrNull() != now) shown += now
            }
        }
    }

    @After fun tearDown() = rig.close()

    /**
     * HLS: each segment starts with a tag that holds only its time, which leaves the picture alone,
     * and has the song's tag again after it; the segment in which the song changes has the old tag
     * and then the new one. An ident, which has a title but is not a song, leaves the song and its
     * picture, and a song without a picture takes it away.
     */
    @Test
    fun inHlsThePictureChangesWithTheSong() {
        val first = ArtworkSamples.bytes("listnr-five-sizes.id3")
        val second = ArtworkSamples.bytes("sca-4bh-song.id3")
        val ident = ArtworkSamples.bytes("iheart-ident.id3")
        val without = ArtworkSamples.bytes("triton-song-no-picture.id3")

        playHls(first, first + second, ident, without)
        rig.runUntil { shown.size > 1 && shown.last().second == null }

        assertEquals(
            listOf(
                null to null,
                "Maribou State - Blackoak" to expected("listnr-five-sizes.id3"),
                "The Babys - Every Time I Think of You" to expected("sca-4bh-song.id3"),
                "Electric Light Orchestra - Mr. Blue Sky" to null,
            ),
            shown,
        )
    }

    /**
     * RTL 102.5's group: in the segment in which the song changes, its title and the JSON that
     * names its picture come in a tag each, in either order, and in one tag from the next segment
     * on. The title after the JSON keeps the picture; the one before it, which has none, takes the
     * last song's away until the JSON comes, right after it. The next title, alone, has no picture.
     */
    @Test
    fun aTitleInATagAfterItsPicturesKeepsThePicture() {
        val before = ArtworkSamples.bytes("rtl-1025-song.id3")
        val picture = ArtworkSamples.bytes("rtl-1025-picture-alone.id3")
        val title = ArtworkSamples.bytes("rtl-1025-title-alone.id3")
        val without = ArtworkSamples.bytes("triton-song-no-picture.id3")

        playHls(before, before + picture + title, title, without)
        rig.runUntil { shown.lastOrNull()?.first == "Electric Light Orchestra - Mr. Blue Sky" }

        val depecheMode = "DEPECHE MODE - PERSONAL JESUS"
        val alfa = "ALFA - ERI SOLO DA INCONTRARE"
        assertEquals(
            listOf(
                null to null,
                depecheMode to expected("rtl-1025-song.id3"),
                depecheMode to expected("rtl-1025-picture-alone.id3"),
                alfa to expected("rtl-1025-picture-alone.id3"),
                alfa to null,
                "Electric Light Orchestra - Mr. Blue Sky" to null,
            ),
            shown,
        )
    }

    /** As [aTitleInATagAfterItsPicturesKeepsThePicture], the title first. */
    @Test
    fun aPictureInATagAfterItsTitleIsTheSongs() {
        val before = ArtworkSamples.bytes("rtl-1025-song.id3")
        val picture = ArtworkSamples.bytes("rtl-1025-picture-alone.id3")
        val title = ArtworkSamples.bytes("rtl-1025-title-alone.id3")
        val alfa = "ALFA - ERI SOLO DA INCONTRARE"

        playHls(before, before + title + picture, picture, picture)
        rig.runUntil { rig.exo.currentPosition > 3_000 }

        assertEquals(
            listOf(
                "DEPECHE MODE - PERSONAL JESUS" to expected("rtl-1025-song.id3"),
                alfa to null,
                alfa to expected("rtl-1025-picture-alone.id3"),
            ),
            shown.drop(1),
        )
    }

    /**
     * The title must come right after the picture's address: after an ident, or more than 2 seconds
     * later in the stream, it is another song's, and has no picture.
     */
    @Test
    fun aPictureInATagOfItsOwnIsOnlyForATitleRightAfterIt() {
        val picture = ArtworkSamples.bytes("rtl-1025-picture-alone.id3")
        val ident = ArtworkSamples.bytes("iheart-ident.id3")
        val title = ArtworkSamples.bytes("rtl-1025-title-alone.id3")
        val alfa = "ALFA - ERI SOLO DA INCONTRARE"
        val pictured = null to expected("rtl-1025-picture-alone.id3")

        playHls(picture + ident + title, NONE, NONE, NONE)
        rig.runUntil { shown.lastOrNull()?.first == alfa }
        assertEquals("After an ident", listOf(null to null, pictured, alfa to null), shown)

        rig.player.stop()
        rig.runUntil { rig.player.state.value.item == null }
        shown.clear()
        playHls(picture, NONE, NONE, title)
        rig.runUntil { shown.lastOrNull()?.first == alfa }
        assertEquals("3 seconds later", listOf(null to null, pictured, alfa to null), shown)
    }

    /** Nor is a title a song's whose address came alone on the connection before. */
    @Test
    fun aPictureInATagOfItsOwnIsNotForATitleOfTheNextConnection() {
        val picture = expected("rtl-1025-picture-alone.id3")
        playHls(ArtworkSamples.bytes("rtl-1025-picture-alone.id3"), NONE, NONE, NONE)
        rig.runUntil { shown.lastOrNull() == null to picture }
        rig.player.pause()
        shown.clear()

        playHls(ArtworkSamples.bytes("rtl-1025-title-alone.id3"), NONE, NONE, NONE)
        rig.runUntil { shown.lastOrNull()?.first == "ALFA - ERI SOLO DA INCONTRARE" }

        assertEquals(
            listOf(null to picture, "ALFA - ERI SOLO DA INCONTRARE" to null),
            shown,
        )
    }

    /** An address beside what is not a song did not come alone: the title after it keeps none. */
    @Test
    fun aPictureBesideWhatIsNotASongIsNotForTheTitleAfterIt() {
        val advert = id3Tag(4, id3Text("TIT2", "AD 4") + id3Link("URL", picture(1)))

        playHls(advert + ArtworkSamples.bytes("rtl-1025-title-alone.id3"), NONE, NONE, NONE)
        rig.runUntil { shown.lastOrNull()?.first == "ALFA - ERI SOLO DA INCONTRARE" }

        assertEquals(
            listOf(null to null, null to picture(1), "ALFA - ERI SOLO DA INCONTRARE" to null),
            shown,
        )
    }

    /** Plays an HLS station of four segments, each starting with its time and one of [tags]. */
    private fun playHls(vararg tags: ByteArray) {
        rig.server.answer(
            "/hls/index.m3u8",
            text(String(fixture("hls-packed/index.m3u8")), "application/vnd.apple.mpegurl"),
        )
        tags.forEachIndexed { index, added ->
            val segment = withTags(fixture("hls-packed/seg$index.aac"), added)
            rig.server.answer("/hls/seg$index.aac", audio(segment))
        }
        rig.player.playStation(rig.station("/hls/index.m3u8", hls = true).id)
    }

    /**
     * ICY from Bauer Media: the address of the next song's document comes with the last song's
     * title, so it shows for the seconds until the title changes, and it stays through what the
     * station sends between songs, which has neither a song nor an address of one.
     */
    @Test
    fun anAddressThatComesBeforeItsSongShowsUntilTheNext() {
        val blocks =
            listOf("new-address-old-song", "song", "between-songs").map {
                ArtworkSamples.bytes("bauer-pt-comercial-$it.icy")
            }
        val stream = withIcyBlocks(repeated(fixture("lc.aac"), 20), blocks)
        rig.server.answer("/live.aac") {
            audio(stream, "audio/aac", "icy-metaint" to "$ICY_INTERVAL")
        }
        val document = expected("bauer-pt-comercial-song.icy")

        rig.player.playStation(rig.station("/live.aac").id)
        rig.runUntil { rig.exo.currentPosition > 3_000 }

        assertEquals(
            listOf(
                null to null,
                "Avicii - Hey Brother" to document,
                "Gracie Abrams - That's So True" to document,
            ),
            shown,
        )
    }

    /** [segment], packed audio that starts with an ID3 tag, with [tags] after that one. */
    private fun withTags(segment: ByteArray, tags: ByteArray): ByteArray {
        val end = 10 + (6..9).fold(0) { size, index -> size shl 7 or segment[index].toInt() }
        return segment.copyOf(end) + tags + segment.copyOfRange(end, segment.size)
    }

    /** An ID3 v2.4 `WXXX` frame with [address], described as [description]. */
    private fun id3Link(description: String, address: String): ByteArray {
        val data = byteArrayOf(3) + "$description\u0000$address".toByteArray()
        return "WXXX".toByteArray() + synchsafe(data.size) + byteArrayOf(0, 0) + data
    }

    private companion object {
        /** No tag but the one with the segment's time. */
        val NONE = ByteArray(0)
    }

    private fun expected(sample: String): String =
        ArtworkSamples.text("expected.tsv")
            .lines()
            .single { it.startsWith("$sample\t") }
            .substringAfterLast('\t')
}
