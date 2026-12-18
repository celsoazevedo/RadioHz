package com.celsoazevedo.radiohz.playback

import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, live behaviour, the default network: when the phone's default network becomes
 * another, a connection that has given sound is opened again over it underneath, without stopping
 * the player, and a wait between tries ends with a try now; at most one such switch comes every 3
 * seconds. The default network is the test's flow; the connections opened again are counted by
 * [StreamConnections.generation].
 */
@RunWith(AndroidJUnit4::class)
class NetworkSwitchTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val station = rig.station("/live.aac")

    @After fun tearDown() = rig.close()

    /** Plays a live station until it has sound. */
    private fun playing() {
        rig.server.answer("/live.aac") { live() }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun aNewDefaultNetworkOpensTheConnectionAgainWithoutStopping() {
        playing()

        rig.network.value = 2
        rig.runUntil { rig.connections.generation == 1L }

        assertEquals(PlayerStatus.Playing, player.state.value.status)
        assertTrue(rig.exo.playWhenReady)
        assertTrue(rig.exo.playbackState != Player.STATE_IDLE)
    }

    @Test
    fun aSwitchWithinThreeSecondsOfTheLastComesThreeSecondsAfterIt() {
        playing()
        rig.network.value = 2
        rig.runUntil { rig.connections.generation == 1L }

        rig.network.value = 3
        rig.passTime(NETWORK_SWITCH_EVERY_MS - 1)
        assertEquals(1L, rig.connections.generation)
        rig.passTime(1)

        rig.runUntil { rig.connections.generation == 2L }
        assertEquals(PlayerStatus.Playing, player.state.value.status)
    }

    /** A switch 3 seconds or more after the last comes at once. */
    @Test
    fun aSwitchThreeSecondsAfterTheLastComesAtOnce() {
        playing()
        rig.network.value = 2
        rig.runUntil { rig.connections.generation == 1L }
        rig.passTime(NETWORK_SWITCH_EVERY_MS)

        rig.network.value = 3

        rig.runUntil { rig.connections.generation == 2L }
    }

    /**
     * The network lost and found again is the same network: nothing is opened again for it. The
     * first network seen is no switch either.
     */
    @Test
    fun theSameNetworkBackIsNoSwitch() {
        playing()

        rig.network.value = null
        rig.passTime(0)
        rig.network.value = 1
        rig.passTime(NETWORK_SWITCH_EVERY_MS)

        assertEquals(0L, rig.connections.generation)
    }

    /** While the player waits between tries, a new network ends the wait with a try now. */
    @Test
    fun aNewNetworkEndsAWaitBetweenTries() {
        rig.server.answer("/live.aac") { n ->
            if (n <= 2) MockResponse.Builder().code(503).build() else live()
        }
        player.playStation(station.id)
        rig.runUntilStopped(1)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStopped(2)
        assertEquals(PlayerStatus.Connecting, player.state.value.status)

        rig.network.value = 2

        rig.runUntil { rig.server.requestsTo("/live.aac") == 3 }
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** A connection still opening goes over whichever network it has: nothing is opened again. */
    @Test
    fun aConnectionStillOpeningIsLeftAsItIs() {
        rig.server.answer("/live.aac") {
            live().newBuilder().headersDelay(1, TimeUnit.HOURS).build()
        }
        player.playStation(station.id)
        rig.runUntil {
            rig.server.requests.isNotEmpty() && rig.exo.playbackState == Player.STATE_BUFFERING
        }

        rig.network.value = 2
        rig.passTime(NETWORK_SWITCH_EVERY_MS)

        assertEquals(0L, rig.connections.generation)
        assertEquals(1, rig.server.requestsTo("/live.aac"))
    }

    private companion object {
        /**
         * The station's stream. Its length is stated: under Robolectric, whose decoders give no
         * sound, Media3 starts playing only once it has read a stream to its end, which one opened
         * again underneath never has. How a connection is opened again is the source's own
         * ([ReconnectingDataSourceTest]); here the player's part is counted, by the generation.
         */
        fun live(): MockResponse = audio(repeated(fixture("lc.aac"), 20))
    }
}
