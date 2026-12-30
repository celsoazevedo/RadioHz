package com.celsoazevedo.radiohz.playback

import android.os.Handler
import android.os.Message
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.validation.MAX_ADDRESS_LENGTH
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.playback.cast.FakeRelay
import com.celsoazevedo.radiohz.testing.SampleData
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, song artwork: the address of the song's picture in the player's state, from a
 * local server sending ICY metadata. Which addresses a piece of metadata gives is
 * [songArtworkAddress]'s own.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class SongArtworkTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val rig = PlayerRig(cast, FakeRelay())
    private val player = rig.player
    private val station = rig.station("/live.aac")

    /** Each song's text, or null, with the picture's address the state had beside it, in order. */
    private val shown = mutableListOf<Pair<String?, String?>>()

    init {
        rig.scope.launch {
            player.state.collect {
                val now = shownNow()
                if (shown.lastOrNull() != now) shown += now
            }
        }
    }

    @After fun tearDown() = rig.close()

    /**
     * The picture comes in the same change as its song, stays through what stations send between
     * songs and through its own address sent again, and goes with a song that has none.
     */
    @Test
    fun thePictureComesWithItsSongAndGoesWithIt() {
        rig.songArtwork(true)
        serve(
            piece("A - One", picture(1)),
            null,
            piece("", ""),
            piece("", null),
            piece(null, "https://station.example/"),
            piece("A - One", picture(1)),
            piece("B - Two", null),
            piece("C - Three", picture(3)),
            piece("D - Four", picture(4)),
        )

        play(until = "D - Four" to picture(4))

        assertEquals(
            listOf(
                null to null,
                "A - One" to picture(1),
                "B - Two" to null,
                "C - Three" to picture(3),
                "D - Four" to picture(4),
            ),
            shown,
        )
    }

    /** A piece with an address and no song information sets the picture, and leaves the song. */
    @Test
    fun anAddressWithoutSongInformationSetsThePictureAlone() {
        rig.songArtwork(true)
        serve(
            piece(null, picture(1)),
            piece("A - One", null),
            piece("", picture(2)),
            piece(null, picture(3)),
        )

        play(until = "A - One" to picture(3))

        assertEquals(
            listOf(
                null to null,
                null to picture(1),
                "A - One" to null,
                "A - One" to picture(2),
                "A - One" to picture(3),
            ),
            shown,
        )
    }

    /**
     * docs/quality.md, untrusted data: the address is trimmed, put in its canonical form and capped
     * as a logo's is, and one that fails counts as none: with a song, the last picture goes.
     */
    @Test
    fun anAddressThatFailsTheChecksCountsAsNone() {
        val start = "http://img.example/"
        val longest = start + "a".repeat(MAX_ADDRESS_LENGTH - start.length - 4) + ".jpg"
        rig.songArtwork(true)
        serve(
            piece("A - One", " HTTP://IMG.example/covers/1.jpg "),
            piece("B - Two", "http://img example/2.jpg"),
            piece("C - Three", longest),
            piece("D - Four", longest.replace(".jpg", "a.jpg")),
            piece("E - Five", picture(5)),
            piece("F - Six", "file:///data/6.jpg"),
        )

        play(until = "F - Six" to null)

        assertEquals(
            listOf(
                null to null,
                "A - One" to picture(1),
                "B - Two" to null,
                "C - Three" to longest,
                "D - Four" to null,
                "E - Five" to picture(5),
                "F - Six" to null,
            ),
            shown,
        )
    }

    /**
     * Off, as by default, no address leaves the player. Switched on, the picture of the song on air
     * shows at once, since the player holds its address, and switched off it goes at once.
     */
    @Test
    fun theSettingShowsAndHidesThePictureAtOnce() {
        serve(piece("A - One", picture(1)), piece("B - Two", picture(2)))
        play(until = "B - Two" to null)
        assertEquals(listOf(null to null, "A - One" to null, "B - Two" to null), shown)

        rig.songArtwork(true)
        assertEquals(picture(2), player.state.value.songArtwork)
        rig.songArtwork(false)
        assertNull(player.state.value.songArtwork)
        rig.songArtwork(true)
        assertEquals(picture(2), player.state.value.songArtwork)
    }

    /** The same song sent again without its address has no picture any more. */
    @Test
    fun theSameSongWithoutItsAddressLosesThePicture() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)), piece("A - One", null))

        play(until = "A - One" to null)

        assertEquals(listOf(null to null, "A - One" to picture(1), "A - One" to null), shown)
    }

    /**
     * A pause, however long, keeps the song and its picture. The connection Play makes knows no
     * song yet, and the picture stays until its first piece: the same song's changes nothing.
     */
    @Test
    fun thePictureStaysThroughANewConnectionInTheMiddleOfItsSong() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))

        player.pause()
        assertEquals("A - One" to picture(1), shownNow())
        shown.clear()
        rig.passTime(HOUR_MS)
        player.play()
        rig.runUntilStatus(PlayerStatus.Connecting)
        rig.runUntil { shownNow() == "A - One" to picture(1) }

        assertEquals(listOf(null to picture(1), "A - One" to picture(1)), shown)
    }

    /**
     * The first piece of a new connection decides about the last one's picture: another song's
     * address takes its place, a song without an address takes it away, and so does an advert,
     * which says that the station sends no song now.
     */
    @Test
    fun theFirstPieceOfANewConnectionDecides() {
        rig.songArtwork(true)
        listOf(
                piece("B - Two", picture(2)) to ("B - Two" to picture(2)),
                piece("B - Two", null) to ("B - Two" to null),
                piece("", "") to (null to null),
                piece("STOP ADBREAK 3", null) to (null to null),
                piece("AD 4", picture(2)) to (null to picture(2)),
            )
            .forEach { (first, expected) ->
                serve(piece("A - One", picture(1)))
                play(until = "A - One" to picture(1))
                player.pause()
                shown.clear()

                serve(first)
                play(until = expected)

                assertEquals(listOf(null to picture(1), expected), shown)
                player.stop()
                rig.runUntil { player.state.value.item == null }
            }
    }

    /** A connection without metadata takes the picture away after 10 seconds of its sound. */
    @Test
    fun aNewConnectionWithoutSongInformationLosesThePicture() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))
        player.pause()

        serve()
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(NO_SONG_INFO_AFTER_MS - 1)
        assertEquals(null to picture(1), shownNow())
        rig.passTime(1)

        assertEquals(null to null, shownNow())
        assertEquals(SongState.None, player.state.value.song)
    }

    /** The picture an address alone set on this connection is not the last one's, and stays. */
    @Test
    fun theTenSecondsLeaveThePictureOfThisConnection() {
        rig.songArtwork(true)
        serve(piece(null, picture(1)))
        play(until = null to picture(1))
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.passTime(NO_SONG_INFO_AFTER_MS)

        assertEquals(SongState.None, player.state.value.song)
        assertEquals(picture(1), player.state.value.songArtwork)
    }

    /**
     * A stream that drops keeps the song and its picture while the player waits to try again and
     * for the network. Each try starts without the song, and when the player gives up on tries that
     * brought no metadata, the picture goes too.
     */
    @Test
    fun theWaitsKeepThePictureAndGivingUpWithoutMetadataTakesItAway() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))
        rig.runUntilStopped()
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        assertEquals("A - One" to picture(1), shownNow())

        rig.online.value = false
        rig.passTime(FIRST_WAIT_MS)
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        assertEquals("A - One" to picture(1), shownNow())

        rig.server.answer("/live.aac") { MockResponse.Builder().code(503).build() }
        rig.online.value = true
        rig.passTime(0)
        rig.runUntilStopped(2)
        assertEquals(null to picture(1), shownNow())
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        assertEquals(null to null, shownNow())
        assertEquals(
            listOf(
                null to null,
                "A - One" to picture(1),
                null to picture(1),
                null to null,
            ),
            shown,
        )
    }

    /** Giving up on a connection that brought the song keeps the song and its picture. */
    @Test
    fun givingUpOnAConnectionWithASongKeepsBoth() {
        rig.songArtwork(true)
        val stream =
            withIcyBlocks(repeated(fixture("lc.aac"), 20), listOf(piece("A - One", picture(1))))
        rig.server.answer(
            "/live.aac",
            audio(stream, "audio/aac", "icy-metaint" to "$ICY_INTERVAL")
                .newBuilder()
                // Enough to know the song, and never enough to sound.
                .throttleBody(100_000, 1, TimeUnit.MINUTES)
                .build(),
        )
        play(until = "A - One" to picture(1))
        assertEquals(PlayerStatus.Connecting, player.state.value.status)

        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)

        assertEquals("A - One" to picture(1), shownNow())
    }

    /**
     * A change of both settings in one write, as an import makes, is one change: on a metered
     * network no state has the address on the way.
     */
    @Test
    fun bothSettingsChangedAtOnceLetNoAddressOut() {
        rig.unmetered.value = false
        rig.settings.settings.update { it.copy(songArtworkWifiOnly = false) }
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to null)
        shown.clear()

        rig.settings.settings.update { it.copy(songArtwork = true, songArtworkWifiOnly = true) }
        rig.passTime(0)
        rig.settings.settings.update { it.copy(songArtwork = false, songArtworkWifiOnly = false) }
        rig.passTime(0)

        assertFalse("$shown", shown.any { it.second != null })
    }

    /**
     * Media3 posts each piece of metadata to the main thread and takes none back, so one of the
     * last station's can come once the next is loaded, even as it connects: it is not the next
     * one's song, nor its picture.
     */
    @Test
    fun metadataOfTheLastStationThatComesLateIsNotTheNextOnes() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))
        val other = rig.station("/other.aac", id = SampleData.meadowTalk.id)
        rig.server.answer("/other.aac", audio(repeated(fixture("lc.aac"), 20)))

        var late = false
        rig.exo.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    // Before the main thread has come to anything Media3 posted meanwhile.
                    if (late || playbackState != Player.STATE_BUFFERING) return
                    late = true
                    deliver(IcyInfo(ByteArray(0), "B - Two", picture(2)))
                }
            },
        )

        player.playStation(other.id)
        rig.runUntil { late }
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(null to null, shownNow())
        assertFalse("$shown", shown.any { it.second == picture(2) || it.first == "B - Two" })
    }

    /**
     * Has Media3's metadata renderer, which the player's own wraps, give [entry] as it does when
     * the main thread comes to its message.
     */
    private fun deliver(entry: Metadata.Entry) {
        val renderers = (0 until rig.exo.rendererCount).map(rig.exo::getRenderer)
        val wrapped = ForwardingRenderer::class.java.getDeclaredField("renderer")
        wrapped.isAccessible = true
        val renderer = wrapped.get(renderers.single { it.trackType == C.TRACK_TYPE_METADATA })
        (renderer as Handler.Callback).handleMessage(
            Message.obtain(null, INVOKE_RENDERER, Metadata(entry)),
        )
    }

    /**
     * Switched off and on while the player connects again, the setting hides the picture and shows
     * what the player still holds: the last connection's, until this one's first piece.
     */
    @Test
    fun theSettingSwitchedAcrossANewConnection() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))
        player.pause()

        rig.songArtwork(false)
        serve(piece("B - Two", null))
        player.play()
        rig.runUntilStatus(PlayerStatus.Connecting)
        assertEquals(null to null, shownNow())
        rig.songArtwork(true)
        assertEquals(null to picture(1), shownNow())
        rig.songArtwork(false)
        rig.runUntil { shownNow() == "B - Two" to null }
        rig.songArtwork(true)

        assertEquals("B - Two" to null, shownNow())
    }

    /**
     * Only on Wi-Fi, on by default: on a metered network the picture goes at once and the song
     * stays, and back on one that is not metered, the picture of the song on air by then shows at
     * once, though its address came on the metered one.
     */
    @Test
    fun onAMeteredNetworkThePictureGoesAndComesBackWithTheNetwork() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))

        rig.unmetered.value = false
        rig.passTime(0)
        assertEquals("A - One" to null, shownNow())

        player.pause()
        serve(piece("B - Two", picture(2)))
        play(until = "B - Two" to null)
        assertFalse("$shown", shown.any { it.second == picture(2) })

        rig.unmetered.value = true
        rig.passTime(0)
        assertEquals("B - Two" to picture(2), shownNow())
    }

    /** Switched off on a metered network, Only on Wi-Fi shows the picture at once; on, it goes. */
    @Test
    fun onlyOnWifiSwitchedOffShowsThePictureOnAMeteredNetwork() {
        rig.unmetered.value = false
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to null)

        wifiOnly(false)
        assertEquals("A - One" to picture(1), shownNow())
        wifiOnly(true)
        assertEquals("A - One" to null, shownNow())
        assertEquals("The setting alone does not decide", false, rig.unmetered.value)

        wifiOnly(false)
        rig.songArtwork(false)
        assertEquals("Song artwork off", "A - One" to null, shownNow())
    }

    /**
     * Without a network nothing can be downloaded, so the picture stays while the last network was
     * not metered, and while it was, stays away. The next network decides again.
     */
    @Test
    fun withoutANetworkThePictureStaysAsItWas() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))
        rig.runUntilStopped()

        rig.online.value = false
        rig.passTime(FIRST_WAIT_MS)
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        assertEquals("A - One" to picture(1), shownNow())

        // Mobile data: the player connects over it, without the picture.
        shown.clear()
        rig.unmetered.value = false
        rig.online.value = true
        rig.runUntil { shownNow() == "A - One" to null }
        assertFalse("$shown", shown.any { it.second != null })
    }

    /** Cast through the phone, a metered network of the phone's counts as it does without. */
    @Test
    fun castThroughThePhoneAMeteredNetworkHidesThePicture() {
        rig.settings.settings.update { it.copy(songArtwork = true, castThroughPhone = true) }
        serve(piece("A - One", picture(1)))
        cast.choose(FakeCastOutput.TELEVISION)
        play(until = "A - One" to picture(1))

        rig.unmetered.value = false
        rig.passTime(0)

        assertEquals("A - One" to null, shownNow())
    }

    /** An alarm that rings with the station loaded is a new connection to it as any other. */
    @Test
    fun anAlarmsConnectionDecidesAsAnyOther() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))
        player.pause()
        shown.clear()

        serve(piece("B - Two", null))
        player.ringOnAlarmStream(true)
        play(until = "B - Two" to null)

        assertEquals(listOf(null to picture(1), "B - Two" to null), shown)
    }

    /** Another station, a saved recording and the player stopped each show without the picture. */
    @Test
    fun whatIsLoadedNextHasNoPicture() {
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        val other = rig.station("/other.aac", id = SampleData.meadowTalk.id)
        rig.server.answer("/other.aac", audio(repeated(fixture("lc.aac"), 20)))
        rig.recordings.put(SampleData.recordingAac)

        listOf(
                { player.playStation(other.id) },
                { player.playRecording(SampleData.recordingAac.id) },
                { player.stop() },
            )
            .forEach { next ->
                play(until = "A - One" to picture(1))
                val before = player.state.value.item
                next()
                rig.runUntil { player.state.value.item != before }
                assertNull(player.state.value.songArtwork)
            }
    }

    /**
     * Through the phone, the state follows the stream the phone reads, and the device keeps the
     * station's logo: what it is given is the station's own picture.
     */
    @Test
    fun castThroughThePhoneThePictureShowsHereAndTheDeviceKeepsTheLogo() {
        val asked = mutableListOf<String>()
        rig.castPicture = {
            asked += it.name
            it.name.toByteArray()
        }
        rig.settings.settings.update { it.copy(songArtwork = true, castThroughPhone = true) }
        serve(piece("A - One", picture(1)), piece("B - Two", picture(2)))
        cast.choose(FakeCastOutput.TELEVISION)

        play(until = "B - Two" to picture(2))
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)

        assertEquals("http://relay.example/picture/${station.name}", cast.media?.imageUrl)
        assertEquals(listOf(station.name), asked)
        assertEquals(1, cast.calls.count { it.startsWith("load") })
    }

    /**
     * Playing here with its picture, a station that goes on through the phone to a device keeps it,
     * and loses it once the device fetches the station itself, from which nothing comes here.
     */
    @Test
    fun movingToADeviceKeepsThePictureWhileThePhoneReadsTheStation() {
        rig.settings.settings.update { it.copy(songArtwork = true, castThroughPhone = true) }
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))
        shown.clear()

        cast.choose(FakeCastOutput.TELEVISION)
        rig.runUntil { cast.media != null }
        player.pause()
        player.play()
        rig.runUntil { shownNow() == "A - One" to picture(1) }
        assertFalse("$shown", shown.any { it.second != picture(1) })

        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        rig.runUntil { cast.media?.url == station.urlResolved }

        assertEquals(null to null, shownNow())
    }

    /**
     * A device that fetches the station itself has its metadata to itself: the picture goes with
     * the song as the station moves there, and the device is given the station's logo.
     */
    @Test
    fun aDeviceThatPlaysByItselfLeavesNoPictureHere() {
        val logo = "https://radio.example/logo.png"
        rig.stations.put(station.copy(favicon = logo))
        rig.songArtwork(true)
        serve(piece("A - One", picture(1)))
        play(until = "A - One" to picture(1))

        cast.choose(FakeCastOutput.TELEVISION)
        rig.runUntil { cast.media != null }

        assertNull(player.state.value.songArtwork)
        assertEquals(SongState.NotKnownYet, player.state.value.song)
        assertEquals(logo, cast.media?.imageUrl)
    }

    private fun wifiOnly(on: Boolean) {
        rig.settings.settings.update { it.copy(songArtworkWifiOnly = on) }
        rig.passTime(0)
    }

    private fun shownNow() =
        player.state.value.let { (it.song as? SongState.Known)?.song?.text to it.songArtwork }

    private fun play(until: Pair<String?, String?>) {
        player.playStation(station.id)
        rig.runUntil { shown.lastOrNull() == until }
    }

    private fun serve(vararg pieces: ByteArray?) {
        val stream = withIcyBlocks(repeated(fixture("lc.aac"), 20), pieces.toList())
        rig.server.answer("/live.aac") {
            audio(stream, "audio/aac", "icy-metaint" to "$ICY_INTERVAL")
        }
    }
}

private const val HOUR_MS = 3_600_000L

/** The message with which Media3's `MetadataRenderer` gives metadata (its own is private). */
private const val INVOKE_RENDERER = 1

/** An ICY block with [title] and the picture's address [url], each left out when null. */
internal fun piece(title: String?, url: String?): ByteArray =
    (title?.let { "StreamTitle='$it';" }.orEmpty() + url?.let { "StreamUrl='$it';" }.orEmpty())
        .toByteArray()

/** The address of song [n]'s picture. */
internal fun picture(n: Int) = "http://img.example/covers/$n.jpg"
