package com.celsoazevedo.radiohz.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.image.FakeLogoStore.Companion.LOGO_COLOUR
import com.celsoazevedo.radiohz.data.image.FakeLogoStore.Companion.colourOf
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.playback.cast.FakeRelay
import com.celsoazevedo.radiohz.testing.SampleData
import kotlin.math.abs
import kotlinx.coroutines.flow.update
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, song artwork and notification and lock screen: the song's picture as the media
 * session's artwork, in a real session. The logo store's fake gives each picture a colour of its
 * own.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class SessionSongArtworkTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val rig = PlayerRig(cast, FakeRelay())
    private val player = rig.player
    private val station = rig.station("/live.aac")

    private val logos = rig.logos
    private val artwork = rig.artwork
    private val sessionPlayer =
        SessionPlayer(rig.context, player, artwork, rig.scope, { it }) { _, _ -> "" }

    /** Each artwork address the session loaded, and whether its bitmap was there at once. */
    private val loads = mutableListOf<Pair<Uri?, Boolean>>()

    /** Each change of what the session shows: its second line and its artwork address. */
    private val changes = mutableListOf<Pair<CharSequence?, Uri?>>()

    /** The title the session shows with each of [changes]. */
    private val titles = mutableListOf<CharSequence?>()

    init {
        sessionPlayer.addListener(
            object : Player.Listener {
                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    changes += mediaMetadata.artist to mediaMetadata.artworkUri
                    titles += mediaMetadata.title
                }
            },
        )
    }

    private val session =
        MediaSession.Builder(rig.context, sessionPlayer)
            .setBitmapLoader(
                object : BitmapLoader by artwork {
                    override fun loadBitmapFromMetadata(metadata: MediaMetadata) =
                        artwork.loadBitmapFromMetadata(metadata)?.also {
                            loads += metadata.artworkUri to it.isDone
                        }
                },
            )
            .build()

    init {
        rig.songArtwork(true)
    }

    @After
    fun tearDown() {
        session.release()
        rig.close()
    }

    /**
     * A song changes the session twice: its text at once, and its picture once the bitmap is ready,
     * so that Media3 has the bitmap as the address changes and never shows no artwork between two.
     */
    @Test
    fun aSongsPictureTakesTheLogosPlaceOnceItsBitmapIsReady() {
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }

        assertEquals(
            listOf("A - One" to artworkUri(station), "A - One" to artworkUri(station, picture(1))),
            changes.dropWhile { it.first != "A - One" },
        )
        assertEquals(artworkUri(station, picture(1)) to true, loads.last())
        assertEquals(colourOf(picture(1)), shownBitmap().getPixel(0, 0))
        assertNull(sessionPlayer.mediaMetadata.artworkData)
    }

    /**
     * What other apps can read of the picture is a number that changes with it, not its address.
     */
    @Test
    fun thePicturesAddressIsNotInTheSession() {
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }

        val uri = checkNotNull(shownUri())
        assertEquals("radiohz", uri.scheme)
        assertEquals(setOf("logo", "song"), uri.queryParameterNames)
        assertTrue(checkNotNull(uri.getQueryParameter("song")).matches(Regex("[0-9a-f]{1,8}")))
        assertFalse("img.example" in uri.toString())
        assertNull(sessionPlayer.mediaMetadata.extras)
        assertNull(sessionPlayer.currentMediaItem?.localConfiguration)
        assertNull(sessionPlayer.currentMediaItem?.requestMetadata?.mediaUri)
        assertTrue(artworkUri(station, picture(1)) != artworkUri(station, picture(2)))
    }

    /** The picture showing stays until the next is ready, and a late one never replaces it. */
    @Test
    fun aPictureThatComesAfterTheNextSongIsNotShown() {
        logos.held.value = setOf(picture(1))
        serve(piece("A - One", picture(1)), piece("B - Two", picture(2)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(2)) }

        logos.held.value = emptySet()
        rig.passTime(0)
        rig.runUntilStopped()

        assertEquals(artworkUri(station, picture(2)), shownUri())
        assertEquals(colourOf(picture(2)), shownBitmap().getPixel(0, 0))
        assertFalse(changes.any { it.second == artworkUri(station, picture(1)) })
    }

    /**
     * While the next song's picture is on its way, the last one stays beside the new song's text:
     * never the logo between the two, nor no artwork.
     */
    @Test
    fun theLastPictureStaysUntilTheNextIsReady() {
        logos.held.value = setOf(picture(2))
        serve(piece("A - One", picture(1)), piece("B - Two", picture(2)))
        player.playStation(station.id)
        rig.runUntil { sessionPlayer.mediaMetadata.artist == "B - Two" }
        rig.passTime(0)
        assertEquals(artworkUri(station, picture(1)), shownUri())

        logos.held.value = emptySet()
        rig.runUntil { shownUri() == artworkUri(station, picture(2)) }

        assertEquals(
            listOf(
                "A - One" to artworkUri(station),
                "A - One" to artworkUri(station, picture(1)),
                "B - Two" to artworkUri(station, picture(1)),
                "B - Two" to artworkUri(station, picture(2)),
            ),
            changes.dropWhile { it.first != "A - One" },
        )
        assertEveryPictureWasReady()
    }

    /** A song without a picture, and the setting switched off, bring the station's logo back. */
    @Test
    fun withoutAPictureTheLogoComesBack() {
        serve(piece("A - One", picture(1)), piece("B - Two", null), piece("C - Three", picture(3)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(3)) }
        assertTrue(changes.contains("B - Two" to artworkUri(station)))

        rig.songArtwork(false)
        rig.runUntil { shownUri() == artworkUri(station) }

        assertEquals(LOGO_COLOUR, shownBitmap().getPixel(0, 0))
        assertEveryPictureWasReady()
    }

    /** While Song artwork is off, no picture is asked for, and the session shows the logo. */
    @Test
    fun switchedOffNoPictureIsAskedFor() {
        rig.songArtwork(false)
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { sessionPlayer.mediaMetadata.artist == "A - One" }
        rig.runUntil { logos.asked.isNotEmpty() }

        assertEquals(artworkUri(station), shownUri())
        assertTrue("${logos.asked}", logos.asked.all { it is Station })
    }

    /**
     * Only on Wi-Fi: on a metered network the session goes back to the logo and asks for no other
     * picture, and off it, shows the picture of the song on air.
     */
    @Test
    fun onAMeteredNetworkTheSessionShowsTheLogo() {
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }

        rig.unmetered.value = false
        rig.runUntil { shownUri() == artworkUri(station) }
        assertEquals(LOGO_COLOUR, shownBitmap().getPixel(0, 0))
        logos.asked.clear()

        rig.server.answer("/live.aac", icy(listOf(piece("B - Two", picture(2)))))
        player.pause()
        player.play()
        rig.runUntil { sessionPlayer.mediaMetadata.artist == "B - Two" }
        assertTrue("${logos.asked}", logos.asked.all { it is Station })

        rig.unmetered.value = true
        rig.runUntil { shownUri() == artworkUri(station, picture(2)) }
        assertEveryPictureWasReady()
    }

    /**
     * Another station shows its own logo in the change that shows its name, and a saved recording
     * of the station its logo, in the change that shows that it is one: never the picture.
     */
    @Test
    fun anotherStationNeverShowsThePictureOfTheOneBefore() {
        val other = rig.station("/other.aac", id = SampleData.meadowTalk.id, name = "Meadow Talk")
        rig.server.answer("/other.aac", audio(repeated(fixture("lc.aac"), 20)))
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }

        player.playStation(other.id)
        rig.runUntil { sessionPlayer.mediaMetadata.title == other.name }
        val withItsName = changes.filterIndexed { index, _ -> titles[index] == other.name }
        assertEquals(setOf(artworkUri(other)), withItsName.map { it.second }.toSet())

        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }
        val recording = SampleData.recordingAac.copy(station = station)
        rig.recordings.put(recording)
        player.playRecording(recording.id)
        val saved = rig.context.getString(R.string.playback_saved_recording)
        rig.runUntil { sessionPlayer.mediaMetadata.artist == saved }
        val asOne = changes.filter { it.first == saved }
        assertEquals(setOf(artworkUri(station)), asOne.map { it.second }.toSet())
    }

    /**
     * Pause, then Play in the middle of a song: the session keeps the picture through the new
     * connection, so its image does not change, though its second line does.
     */
    @Test
    fun aNewConnectionInTheMiddleOfASongChangesNoImage() {
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }
        player.pause()
        changes.clear()

        rig.server.answer("/live.aac", icy(listOf(piece("A - One", picture(1)))))
        player.play()
        rig.runUntil { "A - One" in changes.map { it.first } }
        rig.runUntilStopped(2)

        assertTrue("$changes", "Connecting" in changes.map { it.first })
        assertEquals(
            setOf(artworkUri(station, picture(1))),
            changes.map { it.second }.toSet(),
        )
    }

    /**
     * An edit of the station while its picture shows (docs/data.md, station edits) keeps the
     * picture, whose address changes with the logo behind it, its bitmap ready.
     */
    @Test
    fun anEditOfTheStationKeepsThePicture() {
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }

        val logo = "https://logos.example/riverside.png"
        rig.stationEdits.put(StationEdit(station.id, name = "Riverside", favicon = logo))
        val edited = station.copy(favicon = logo)
        rig.runUntil { shownUri() == artworkUri(edited, picture(1)) }

        assertEquals("Riverside", sessionPlayer.mediaMetadata.title)
        assertEquals(colourOf(picture(1)), shownBitmap().getPixel(0, 0))
        assertEveryPictureWasReady()
    }

    /**
     * An artwork address with a picture the session has not prepared gives the station's logo: the
     * picture's own address cannot be read from it.
     */
    @Test
    fun aPictureNotPreparedGivesTheLogo() {
        val future = artwork.loadBitmap(artworkUri(station, picture(1)))
        rig.runUntil { future.isDone }

        assertEquals(LOGO_COLOUR, future.get().getPixel(0, 0))
        assertEquals(listOf<Any>(station), logos.asked)
    }

    /** A device the station moves to is given the logo, while the session shows the picture. */
    @Test
    fun aDevicesPictureIsTheLogo() {
        serve(piece("A - One", picture(1)))
        player.playStation(station.id)
        rig.runUntil { shownUri() == artworkUri(station, picture(1)) }
        var given: ByteArray? = null
        rig.castPicture = { artwork.jpeg(it).also { jpeg -> given = jpeg } }
        rig.settings.settings.update { it.copy(castThroughPhone = true) }

        cast.choose(FakeCastOutput.TELEVISION)
        rig.runUntil { given != null }

        assertEquals(artworkUri(station, picture(1)), shownUri())
        val jpeg = checkNotNull(given)
        val pixel = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size).getPixel(0, 0)
        assertTrue(Integer.toHexString(pixel), isNear(LOGO_COLOUR, pixel))
        assertFalse(isNear(colourOf(picture(1)), pixel))
    }

    /**
     * Media3 had the bitmap of each picture, and of the logo after one, as it asked: only a
     * station's first logo is waited for.
     */
    private fun assertEveryPictureWasReady() {
        val afterTheFirst = loads.dropWhile { it.first?.getQueryParameter("song") == null }
        assertTrue("$loads", afterTheFirst.isNotEmpty() && afterTheFirst.all { it.second })
    }

    /** Whether [pixel] is [colour] but for what a JPEG loses of it. */
    private fun isNear(colour: Int, pixel: Int) =
        listOf(Color::red, Color::green, Color::blue).all { abs(it(colour) - it(pixel)) < 16 }

    /**
     * Serves the station, sending [pieces] once it sounds. Media3 gives the first block the start's
     * time, wherever it is, so a song without a picture comes there.
     */
    private fun serve(vararg pieces: ByteArray) {
        val blocks = listOf(piece("Before", null)) + List(BLOCKS_BETWEEN) { null } + pieces
        rig.server.answer("/live.aac", icy(blocks))
    }

    private fun icy(blocks: List<ByteArray?>): MockResponse =
        audio(
            withIcyBlocks(repeated(fixture("lc.aac"), 20), blocks),
            "audio/aac",
            "icy-metaint" to "$ICY_INTERVAL",
        )

    private fun shownUri(): Uri? = sessionPlayer.mediaMetadata.artworkUri

    /** The bitmap the session's own loader has for what it shows, which must be there at once. */
    private fun shownBitmap(): Bitmap =
        checkNotNull(session.bitmapLoader.loadBitmapFromMetadata(sessionPlayer.mediaMetadata)).get()

    private companion object {
        /** About 4 seconds of the stream. */
        const val BLOCKS_BETWEEN = 50
    }
}
