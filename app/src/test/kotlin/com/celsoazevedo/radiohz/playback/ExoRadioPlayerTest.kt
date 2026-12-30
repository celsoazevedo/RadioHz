package com.celsoazevedo.radiohz.playback

import android.Manifest
import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TEST_USER_AGENT
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowPowerManager

/**
 * The real player playing stations from a local server: docs/playback.md, the player and its
 * service, network sources, stream addresses and live behaviour, and docs/data.md, the station
 * copy. Song information, history, saved recordings, the recorder and the sleep timer have their
 * own tests.
 */
@RunWith(AndroidJUnit4::class)
class ExoRadioPlayerTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val live = repeated(fixture("lc.aac"), 20)

    @After fun tearDown() = rig.close()

    @Test
    fun aStationPlaysThroughTheStreamClient() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        val request = rig.server.requests.single()
        assertEquals(TEST_USER_AGENT, request.headers["User-Agent"])
        assertEquals(PlayerItem.LiveStation(station), player.state.value.item)
        assertTrue("The service is started to play outside the app", rig.serviceStarts > 0)
    }

    /**
     * The rig turns Media3's stuck-player checks off (PlayerRig.exo): on the media clock, which
     * moves on by itself while Media3 waits for its other threads, their minutes could pass in
     * seconds of a busy machine. Here the stream is held while the media clock moves on 11 minutes,
     * past the 10 after which Media3 would fail it as stuck buffering, and it plays once it
     * arrives.
     */
    @Test
    fun aStreamHeldPastMediaThreesStuckBufferingTimeStillPlays() {
        val held = CountDownLatch(1)
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac") {
            held.await(10, TimeUnit.SECONDS)
            audio(live)
        }
        player.playStation(station.id)
        rig.runUntil {
            rig.server.requests.isNotEmpty() && rig.exo.playbackState == Player.STATE_BUFFERING
        }

        rig.mediaClock.advanceTime(11.minutes.inWholeMilliseconds)
        // Runs after everything the media clock had due by now, the stuck check among it.
        var caughtUp = false
        rig.mediaClock.createHandler(Looper.getMainLooper(), null).post { caughtUp = true }
        rig.runUntil { caughtUp }
        held.countDown()

        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** docs/data.md, the station copy: the player says which station is in use, then reads it. */
    @Test
    fun theStationIsInUseBeforeItsRowIsRead() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        // Read once to load it, then again as the player follows its row for the user's edits.
        assertEquals(
            listOf("inUse ${station.id}", "read ${station.id}", "read ${station.id}"),
            rig.dataEvents,
        )
    }

    @Test
    fun aStationConnectsBeforeItPlays() {
        val station = rig.station("/live.aac")
        rig.server.answer(
            "/live.aac",
            audio(live).newBuilder().headersDelay(1, TimeUnit.SECONDS).build(),
        )

        player.playStation(station.id)

        rig.runUntilStatus(PlayerStatus.Connecting)
    }

    /**
     * An Icecast entry a search shows is copied into the stations before its row is read, and plays
     * from its copy (docs/data.md, the Icecast directory).
     */
    @Test
    fun anIcecastEntryPlaysFromItsCopy() {
        val entry =
            SampleData.harbourJazz.copy(
                url = rig.server.url("/icecast.aac"),
                urlResolved = "",
                source = StationSource.Icecast,
            )
        rig.stations.putIcecastEntries(entry)
        rig.server.answer("/icecast.aac", audio(live))

        player.playStation(entry.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(PlayerItem.LiveStation(entry), player.state.value.item)
        assertEquals(entry, rig.stations.storedOrNull(entry.id))
    }

    /** A station that is not stored loads nothing, and never starts the service. */
    @Test
    fun aStationNotStoredLoadsNothing() {
        player.playStation("0a1b2c3d-0000-4000-8000-00000000dead")
        rig.runUntil { rig.dataEvents.size == 3 }

        assertEquals(PlayerState(), player.state.value)
        assertEquals("inUse null", rig.dataEvents.last())
        assertEquals(0, rig.serviceStarts)
    }

    /** A station that is not stored, chosen while another plays, stops that one and unloads it. */
    @Test
    fun aStationNotStoredStopsAndUnloadsTheOneLoaded() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.playStation("0a1b2c3d-0000-4000-8000-00000000dead")
        rig.runUntil { player.state.value.item == null }

        assertEquals(PlayerState(), player.state.value)
        assertEquals(Player.STATE_IDLE, rig.exo.playbackState)
        assertEquals("inUse null", rig.dataEvents.last())
    }

    /**
     * docs/data.md, damage to each store: Play on a station whose row cannot be read shows the
     * error state, the station by its ID alone, and Retry reads the row again.
     */
    @Test
    fun aStationWhoseRowCannotBeReadShowsTheErrorAndRetryReadsItAgain() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        rig.rowsUnreadable = true

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Error)

        val shown = (player.state.value.item as PlayerItem.LiveStation).station
        assertEquals(station.id, shown.id)
        assertEquals("", shown.name)
        assertEquals(0, rig.serviceStarts)

        rig.rowsUnreadable = false
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(PlayerItem.LiveStation(station), player.state.value.item)
    }

    /** Live behaviour: Pause stops loading. Play connects to the live stream again. */
    @Test
    fun pauseStopsLoadingAndPlayConnectsAgain() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.pause()

        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertEquals(Player.STATE_IDLE, rig.exo.playbackState)

        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(2, rig.server.requestsTo("/live.aac"))
    }

    /** The player interface: playing the station already loaded plays it if paused. */
    @Test
    fun playingTheLoadedStationAgainPlaysIt() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        player.pause()

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(
            "Playing it while it plays does not connect again",
            2,
            rig.server.requestsTo("/live.aac"),
        )
    }

    @Test
    fun anotherStationReplacesTheOneLoaded() {
        val first = rig.station("/first.aac")
        val second = rig.station("/second.aac", id = "0a1b2c3d-0000-4000-8000-000000000002")
        rig.server.answer("/first.aac", audio(live))
        rig.server.answer("/second.aac", audio(live))
        player.playStation(first.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.playStation(second.id)
        rig.runUntil {
            player.state.value.status == PlayerStatus.Playing &&
                player.state.value.item == PlayerItem.LiveStation(second)
        }

        assertEquals("inUse ${second.id}", rig.dataEvents.first { it.endsWith(second.id) })
    }

    /** Stream addresses: the resolved URL first, then the plain URL. */
    @Test
    fun theResolvedAddressIsTriedFirstThenThePlainOne() {
        val station = rig.station("/resolved.aac").copy(url = rig.server.url("/plain.aac"))
        rig.stations.put(station)
        rig.server.answer("/resolved.aac", MockResponse.Builder().code(503).build())
        rig.server.answer("/plain.aac", audio(live))

        player.playStation(station.id)
        rig.runUntilStopped(1)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(
            listOf("/resolved.aac", "/plain.aac"),
            rig.server.requests.map { it.url.encodedPath },
        )
    }

    /**
     * Stream addresses: a playlist that cannot be fetched is a failed connection, so the plain URL
     * is tried next.
     */
    @Test
    fun aPlaylistThatCannotBeFetchedMovesToThePlainAddress() {
        val station = rig.station("/list.pls").copy(url = rig.server.url("/plain.aac"))
        rig.stations.put(station)
        rig.server.answer("/list.pls", MockResponse.Builder().code(404).build())
        rig.server.answer("/plain.aac", audio(live))

        player.playStation(station.id)
        assertTrue(
            "A playlist that could not be fetched left the player connecting",
            rig.holdsSoon { player.awakeUntilMs.value != null },
        )
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(
            listOf("/list.pls", "/plain.aac"),
            rig.server.requests.map { it.url.encodedPath },
        )
    }

    /** Stream addresses: a station marked HLS is given to Media3 as HLS. */
    @Test
    fun anHlsStationPlaysAsHls() {
        val station = rig.station("/hls/index.m3u8", hls = true)
        listOf("index.m3u8", "seg0.ts", "seg1.ts", "seg2.ts", "seg3.ts").forEach { name ->
            rig.server.answer(
                "/hls/$name",
                audio(fixture("hls-ts/$name"), "application/octet-stream"),
            )
        }

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertTrue(rig.server.requestsTo("/hls/seg0.ts") > 0)
    }

    /**
     * Network sources: HLS keeps Media3's own retries, so a segment that fails once is loaded again
     * while the station plays on: the player sees no error and connects no more.
     */
    @Test
    fun anHlsSegmentThatFailsOnceIsLoadedAgain() {
        val station = rig.station("/hls/index.m3u8", hls = true)
        listOf("index.m3u8", "seg0.ts", "seg2.ts", "seg3.ts").forEach { name ->
            rig.server.answer(
                "/hls/$name",
                audio(fixture("hls-ts/$name"), "application/octet-stream"),
            )
        }
        rig.server.answer("/hls/seg1.ts") { n ->
            if (n == 1) MockResponse.Builder().code(503).build()
            else audio(fixture("hls-ts/seg1.ts"), "application/octet-stream")
        }

        player.playStation(station.id)
        rig.runUntil { rig.server.requestsTo("/hls/seg3.ts") > 0 }
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(2, rig.server.requestsTo("/hls/seg1.ts"))
        assertEquals(null, rig.exo.playerError)
        assertEquals(1, rig.server.requestsTo("/hls/index.m3u8"))
    }

    /**
     * docs/data.md, caps and time-outs: an HLS playlist is read only up to its cap, so one that is
     * larger, or never ends, fails while it is read and nothing of it is played.
     */
    @Test
    fun anHlsPlaylistOverItsCapFails() {
        val station = rig.station("/hls/index.m3u8", hls = true)
        val comment = "#" + "x".repeat(1023) + "\n"
        val playlist =
            String(fixture("hls-ts/index.m3u8"))
                .replaceFirst("\n", "\n" + comment.repeat((MAX_HLS_PLAYLIST_BYTES / 1024).toInt()))
        rig.server.answer("/hls/index.m3u8", text(playlist, "application/vnd.apple.mpegurl"))
        rig.server.answer("/hls/seg0.ts", audio(fixture("hls-ts/seg0.ts"), "video/mp2t"))

        player.playStation(station.id)
        rig.runUntil {
            rig.server.requestsTo("/hls/seg0.ts") > 0 ||
                (rig.exo.playbackState == Player.STATE_IDLE && !rig.exo.playWhenReady)
        }

        assertEquals(0, rig.server.requestsTo("/hls/seg0.ts"))
    }

    /**
     * docs/quality.md, network: everything an HLS stream leads to, its master and media playlists,
     * its key and its segments, is fetched through the app's client, which alone sets the
     * User-Agent.
     */
    @Test
    fun everyPartOfAnHlsStreamComesThroughTheAppsClient() {
        val station = rig.station("/hls/master.m3u8", hls = true)
        val key = ByteArray(16) { it.toByte() }
        val media =
            String(fixture("hls-ts/index.m3u8"))
                .replaceFirst("#EXTINF", "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF")
        rig.server.answer(
            "/hls/master.m3u8",
            text("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=64000\nindex.m3u8\n", HLS_TYPE),
        )
        rig.server.answer("/hls/index.m3u8", text(media, HLS_TYPE))
        rig.server.answer("/hls/key.bin", audio(key, "application/octet-stream"))
        for (index in 0..3) {
            val segment = encrypted(fixture("hls-ts/seg$index.ts"), key, sequence = index)
            rig.server.answer("/hls/seg$index.ts", audio(segment, "video/mp2t"))
        }

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        val paths = rig.server.requests.map { it.url.encodedPath }
        assertTrue(paths.toString(), paths.containsAll(listOf("/hls/key.bin", "/hls/seg0.ts")))
        assertTrue(rig.server.requests.all { it.headers["User-Agent"] == TEST_USER_AGENT })
    }

    /**
     * docs/data.md, untidy data: an address written as numbers is stored as sent, from the
     * directory or a backup, and checked when used: a refused one is never contacted.
     */
    @Test
    fun aStoredStationAtARefusedAddressIsNeverContacted() {
        for (address in listOf("http://10.0.0.1:9/live.aac", "https://[fd00::1]:9/live.m3u8")) {
            val station = rig.station("/unused").copy(urlResolved = address, url = address)
            rig.stations.put(station)

            player.playStation(station.id)
            rig.runUntil { rig.exo.playerError != null }

            assertTrue(
                generateSequence<Throwable>(rig.exo.playerError) { it.cause }
                    .any { it is AddressRefusedException },
            )
            player.exit()
        }
        assertEquals(0, rig.server.requests.size)
    }

    /** docs/quality.md, network: an HLS segment or key at a refused address is never fetched. */
    @Test
    fun anHlsSegmentOrKeyAtARefusedAddressFails() {
        val refused = "http://10.0.0.1:9"
        val playlists =
            listOf(
                String(fixture("hls-ts/index.m3u8")).replace("seg0.ts", "$refused/seg0.ts"),
                String(fixture("hls-ts/index.m3u8"))
                    .replaceFirst(
                        "#EXTINF",
                        "#EXT-X-KEY:METHOD=AES-128,URI=\"$refused/key.bin\"\n#EXTINF",
                    ),
            )
        for (playlist in playlists) {
            val station = rig.station("/hls/index.m3u8", hls = true)
            rig.server.answer("/hls/index.m3u8", text(playlist, HLS_TYPE))

            player.playStation(station.id)
            rig.runUntil { rig.exo.playerError != null }

            assertTrue(
                generateSequence<Throwable>(rig.exo.playerError) { it.cause }
                    .any { it is AddressRefusedException },
            )
            player.exit()
        }
    }

    /** Stream addresses: a PLS playlist is resolved by the app, through the same client. */
    @Test
    fun aPlaylistIsResolvedToItsStream() {
        val station = rig.station("/listen.pls")
        rig.server.answer("/listen.pls", text("[playlist]\nFile1=${rig.server.url("/live.aac")}\n"))
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(
            listOf("/listen.pls", "/live.aac"),
            rig.server.requests.map { it.url.encodedPath },
        )
        assertTrue(rig.server.requests.all { it.headers["User-Agent"] == TEST_USER_AGENT })
    }

    /**
     * Stream addresses: a station the user added, whose address is as entered, plays a playlist
     * known only by its content type; a station from radio-browser is played at its address as it
     * is, since radio-browser has followed its playlists already.
     */
    @Test
    fun aSavedStationsPlaylistIsKnownByItsContentType() {
        val station = rig.station("/listen.php").copy(source = StationSource.Own)
        rig.stations.put(station)
        rig.server.answer("/listen.php", text("[playlist]\nFile1=${rig.server.url("/live.aac")}\n"))
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        // The entry is asked for its type too, as it may be one more playlist, then played.
        assertEquals(
            listOf("/listen.php", "/live.aac", "/live.aac"),
            rig.server.requests.map { it.url.encodedPath },
        )
    }

    /** docs/quality.md, addresses: a redirect is followed, and checked. */
    @Test
    fun aRedirectIsFollowed() {
        val station = rig.station("/old.aac")
        rig.server.answer(
            "/old.aac",
            MockResponse.Builder().code(302).addHeader("Location", "/live.aac").build(),
        )
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)

        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** A redirect to an address the app may not contact fails without connecting there. */
    @Test
    fun aRedirectToARefusedAddressFails() {
        val station = rig.station("/old.aac")
        rig.server.answer(
            "/old.aac",
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "http://10.0.0.1/live.aac")
                .build(),
        )

        player.playStation(station.id)
        rig.runUntilStopped(1)

        assertEquals(PlayerStatus.Connecting, player.state.value.status)
        assertEquals(1, rig.server.requests.size)
    }

    /** A redirect loop is a failed connection like any other, and ends in the error state. */
    @Test
    fun aRedirectLoopEndsInTheErrorState() {
        val station = rig.station("/a.aac")
        rig.server.answer(
            "/a.aac",
            MockResponse.Builder().code(302).addHeader("Location", "/b.aac").build(),
        )
        rig.server.answer(
            "/b.aac",
            MockResponse.Builder().code(302).addHeader("Location", "/a.aac").build(),
        )

        player.playStation(station.id)
        rig.runUntilStopped(3)
        rig.passTime(GIVE_UP_AFTER_MS)

        assertEquals(PlayerStatus.Error, player.state.value.status)
    }

    /**
     * Live behaviour: a dropped connection is tried again after waits that double from 1 second; it
     * shows as reconnecting once the station has played. The stream's length is known, so it is not
     * opened again underneath ([ReconnectingDataSourceTest]): its end reaches the player, which
     * tries again itself, as for a connection that fails to open.
     */
    @Test
    fun aDroppedStreamIsTriedAgainAfterWaitsThatDouble() {
        val station = rig.station("/live.aac")
        val short = repeated(fixture("lc.aac"), 2)
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(short) else MockResponse.Builder().code(503).build()
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        var wait = FIRST_WAIT_MS
        for (attempt in 2..5) {
            rig.runUntilStopped(attempt - 1)
            assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
            rig.passTime(wait - 1)
            assertEquals(Player.STATE_IDLE, rig.exo.playbackState)
            rig.passTime(1)
            rig.runUntil { rig.server.requestsTo("/live.aac") == attempt }
            wait *= 2
        }
        assertEquals(16_000L, wait)
    }

    @Test
    fun theWaitsDoubleUpTo30Seconds() {
        val waits = generateSequence(FIRST_WAIT_MS, ::waitAfterMs).take(8).toList()

        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L),
            waits,
        )
    }

    @Test
    fun aDroppedStreamThatComesBackPlaysAgain() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac") { audio(repeated(fixture("lc.aac"), 2)) }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)

        rig.passTime(FIRST_WAIT_MS)

        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(2, rig.server.requestsTo("/live.aac"))
    }

    /**
     * A stream whose format changes after a reconnect plays on; the recording is the recorder's.
     */
    @Test
    fun aStreamThatChangesFormatAfterAReconnectPlaysOn() {
        val station = rig.station("/live")
        rig.server.answer("/live") { n ->
            if (n == 1) audio(repeated(fixture("mp3-44k.mp3"), 2), "audio/mpeg") else audio(live)
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)

        rig.passTime(FIRST_WAIT_MS)

        rig.runUntil {
            rig.server.requestsTo("/live") == 2 && player.state.value.status == PlayerStatus.Playing
        }
    }

    /** Live behaviour: after 2 minutes without sound the player stops, with an error. */
    @Test
    fun aStalledStreamIsAnErrorAfterTwoMinutes() {
        val station = rig.station("/live.aac")
        rig.server.answer(
            "/live.aac",
            audio(live).newBuilder().headersDelay(1, TimeUnit.HOURS).build(),
        )
        player.playStation(station.id)
        rig.runUntil {
            rig.server.requests.isNotEmpty() && rig.exo.playbackState == Player.STATE_BUFFERING
        }

        rig.passTime(GIVE_UP_AFTER_MS - 1)
        assertEquals(PlayerStatus.Connecting, player.state.value.status)
        rig.passTime(1)

        assertEquals(PlayerStatus.Error, player.state.value.status)
        assertEquals(Player.STATE_IDLE, rig.exo.playbackState)
    }

    /** Live behaviour: a station without sound for 1 minute 59 seconds has not failed. */
    @Test
    fun aStationWithoutSoundForOneMinuteFiftyNineSecondsHasNotFailed() {
        dropThenFailEveryTry()

        rig.passTime((1.minutes + 59.seconds).inWholeMilliseconds)

        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        assertEquals(emptyList<String>(), rig.stations.refreshedStations)
    }

    /** Live behaviour: a station without sound fails at 2 minutes. */
    @Test
    fun aStationWithoutSoundFailsAtTwoMinutes() {
        val station = dropThenFailEveryTry()
        rig.passTime((1.minutes + 59.seconds).inWholeMilliseconds)

        rig.passTime(1.seconds.inWholeMilliseconds)

        assertEquals(PlayerStatus.Error, player.state.value.status)
        rig.runUntil { rig.stations.refreshedStations.isNotEmpty() }
        assertEquals(listOf(station.id), rig.stations.refreshedStations)
    }

    /** Plays a station whose stream ends, and whose every try after that fails. */
    private fun dropThenFailEveryTry(): Station {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)
        return station
    }

    /**
     * Live behaviour: a station chosen while another connects has 2 minutes of its own, not what is
     * left of the other's.
     */
    @Test
    fun aStationChosenWhileAnotherConnectsHasTwoMinutesOfItsOwn() {
        val stalled = audio(live).newBuilder().headersDelay(1, TimeUnit.HOURS).build()
        val first = rig.station("/first.aac")
        val second = rig.station("/second.aac", id = "0a1b2c3d-0000-4000-8000-000000000002")
        rig.server.answer("/first.aac", stalled)
        rig.server.answer("/second.aac", stalled)
        player.playStation(first.id)
        rig.runUntil {
            rig.server.requests.isNotEmpty() && rig.exo.playbackState == Player.STATE_BUFFERING
        }
        rig.passTime(50_000)

        player.playStation(second.id)
        rig.runUntil {
            rig.server.requestsTo("/second.aac") == 1 &&
                rig.exo.playbackState == Player.STATE_BUFFERING
        }
        rig.passTime(GIVE_UP_AFTER_MS - 1)

        assertEquals(PlayerItem.LiveStation(second), player.state.value.item)
        assertEquals(
            "The second station gave up within the time left of the first's",
            PlayerStatus.Connecting,
            player.state.value.status,
        )
        assertEquals(emptyList<String>(), rig.stations.refreshedStations)
        rig.passTime(1)
        assertEquals(PlayerStatus.Error, player.state.value.status)
        rig.runUntil { rig.stations.refreshedStations.isNotEmpty() }
        assertEquals(listOf(second.id), rig.stations.refreshedStations)
    }

    /** After a drop, a reconnection that stalls reaches the error after 2 minutes too. */
    @Test
    fun aReconnectionThatStallsIsAnErrorAfterTwoMinutes() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else audio(live).newBuilder().headersDelay(1, TimeUnit.HOURS).build()
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil {
            rig.server.requests.size == 2 && rig.exo.playbackState == Player.STATE_BUFFERING
        }
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)

        rig.passTime(GIVE_UP_AFTER_MS)

        assertEquals(PlayerStatus.Error, player.state.value.status)
    }

    /**
     * Live behaviour: the error comes after 2 minutes of failed tries, at 0, 1, 3, 7, 15, 31, 61
     * and 91 seconds, stops the tries, and refreshes the station's data from radio-browser once.
     * Retry is Play.
     */
    @Test
    fun twoMinutesOfFailedTriesAreAnErrorThatRefreshesTheStationOnce() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac") { n ->
            if (n <= 8) MockResponse.Builder().code(503).build() else audio(live)
        }
        player.playStation(station.id)

        var tries = 1
        var wait = FIRST_WAIT_MS
        var passed = 0L
        val triedAt = mutableListOf(passed)
        while (passed + wait < GIVE_UP_AFTER_MS) {
            rig.runUntilStopped(tries)
            rig.passTime(wait)
            passed += wait
            triedAt += passed
            wait = waitAfterMs(wait)
            tries++
        }
        rig.runUntilStopped(tries)
        assertEquals(listOf(0L, 1, 3, 7, 15, 31, 61, 91).map { it * 1_000 }, triedAt)
        assertEquals(tries, rig.server.requestsTo("/live.aac"))
        rig.passTime(GIVE_UP_AFTER_MS - passed)
        rig.runUntil { rig.stations.refreshedStations.isNotEmpty() }

        assertEquals(PlayerStatus.Error, player.state.value.status)
        assertEquals(listOf(station.id), rig.stations.refreshedStations)
        rig.passTime(10 * 60_000)
        assertEquals("No tries after the error", tries, rig.server.requestsTo("/live.aac"))

        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(listOf(station.id), rig.stations.refreshedStations)
    }

    /** A station with no usable address goes to the error state at once, and is refreshed. */
    @Test
    fun aStationWithNoUsableAddressIsAnError() {
        val station =
            rig.station("/live.aac").copy(urlResolved = "ftp://streams.example/a", url = "")
        rig.stations.put(station)

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Error)

        rig.runUntil { rig.stations.refreshedStations == listOf(station.id) }
        assertTrue(rig.server.requests.isEmpty())
    }

    /** Live behaviour: without a network the player waits, without an error, and then connects. */
    @Test
    fun withoutANetworkThePlayerWaitsAndConnectsWhenItReturns() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        rig.online.value = false

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.passTime(10 * 60_000)

        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        assertTrue(rig.server.requests.isEmpty())

        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun losingTheNetworkWhileWaitingToTryAgainWaitsForIt() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac") { n ->
            if (n == 1) MockResponse.Builder().code(503).build() else audio(live)
        }
        player.playStation(station.id)
        rig.runUntilStopped(1)

        rig.online.value = false
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.passTime(GIVE_UP_AFTER_MS * 2)
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)

        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun aConnectionThatFailsWithoutANetworkWaitsForIt() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 2)))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.online.value = false

        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
    }

    /**
     * Player settings: another app taking audio focus for good pauses, as the user's Pause does.
     */
    @Test
    fun losingAudioFocusForGoodPauses() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS)

        rig.runUntilStatus(PlayerStatus.Paused)
        rig.runUntil { rig.exo.playbackState == Player.STATE_IDLE }
    }

    /** Player settings: a call pauses without disconnecting; playback resumes when it ends. */
    @Test
    fun aShortFocusLossPausesAndResumesWithoutReconnecting() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rig.runUntilStatus(PlayerStatus.Paused)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(PlayerStatus.Paused, player.state.value.status)

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_GAIN)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1, rig.server.requestsTo("/live.aac"))
    }

    /**
     * The media session and ending a recording: during a call the player still wants to play, and
     * the session shows it as ExoPlayer would, held by a transient focus loss, not as the user's
     * pause; so swiping the app away keeps it going. The user's pause does not want to play.
     */
    @Test
    fun aCallIsShownAsHeldNotAsAPause() {
        val session =
            SessionPlayer(rig.context, player, rig.artwork, rig.scope, { it }) { _, _ -> "" }
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rig.runUntilStatus(PlayerStatus.Paused)

        assertTrue(player.wantsToPlay.value)
        rig.runUntil {
            session.playWhenReady &&
                session.playbackSuppressionReason ==
                    Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        }

        player.pause()

        assertFalse(player.wantsToPlay.value)
        rig.runUntil {
            !session.playWhenReady &&
                session.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        }
    }

    /** Player settings: unplugging headphones pauses. */
    @Test
    fun unpluggingHeadphonesPauses() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))

        rig.runUntilStatus(PlayerStatus.Paused)
        rig.runUntil { rig.exo.playbackState == Player.STATE_IDLE }
    }

    /**
     * Player settings: media usage and music content, with audio focus handled, a network wake lock
     * while playing, and audio offload allowed while nothing is recorded.
     */
    @Test
    fun thePlayerIsSetUpForMusicWithANetworkWakeLock() {
        shadowOf(rig.context as Application).grantPermissions(Manifest.permission.WAKE_LOCK)
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(C.USAGE_MEDIA, rig.exo.audioAttributes.usage)
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, rig.exo.audioAttributes.contentType)
        assertEquals(
            "Audio offload is allowed while nothing is recorded",
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED,
            rig.exo.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode,
        )
        rig.runUntil { ShadowPowerManager.getLatestWakeLock()?.isHeld == true }
    }

    /** Exit: stops playback, unloads, tells the data layer, and closes the app's screens. */
    @Test
    fun exitStopsEverythingAndClosesTheScreens() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.exit()

        assertEquals(PlayerState(), player.state.value)
        assertEquals(PlayerProgress(), player.progress.value)
        assertEquals(Player.STATE_IDLE, rig.exo.playbackState)
        assertEquals("inUse null", rig.dataEvents.last())
        assertEquals(1, rig.screensClosed)
    }
}

/** The MIME type of an HLS playlist. */
private const val HLS_TYPE = "application/vnd.apple.mpegurl"

/**
 * [segment] encrypted as HLS's AES-128 method does when the playlist gives no IV: AES in CBC mode
 * with PKCS #7 padding, the IV being the segment's media sequence number.
 */
private fun encrypted(segment: ByteArray, key: ByteArray, sequence: Int): ByteArray {
    val iv = ByteArray(16).also { it[15] = sequence.toByte() }
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return cipher.doFinal(segment)
}
