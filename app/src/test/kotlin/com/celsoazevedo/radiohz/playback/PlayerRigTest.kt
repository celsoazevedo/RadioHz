package com.celsoazevedo.radiohz.playback

import android.os.Handler
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.cast.CastMedia
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The rig itself: the real player gets to each state however its threads are scheduled. */
@RunWith(AndroidJUnit4::class)
class PlayerRigTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val rig = PlayerRig(cast)

    @After fun tearDown() = rig.close()

    /**
     * A stream longer than Media3's usual 50 seconds of buffer plays when Media3's loader reads
     * ahead of its playback thread, as it can on a busy machine. The playback thread is held while
     * the loader reads the first 90% of a 61-second stream; the rest comes later.
     */
    @Test
    fun aLongStreamPlaysWhenTheLoaderRunsAhead() {
        val live = repeated(fixture("lc.aac"), 20)
        val station = rig.station("/live.aac")
        val requested = CountDownLatch(1)
        val answer = CountDownLatch(1)
        rig.server.answer("/live.aac") {
            requested.countDown()
            answer.await(HOLD_S, TimeUnit.SECONDS)
            audio(live)
                .newBuilder()
                .throttleBody(live.size * 9L / 10, REST_S, TimeUnit.SECONDS)
                .build()
        }

        rig.player.playStation(station.id)
        rig.runUntil { requested.count == 0L }
        // Nothing is read until the answer: hold the playback thread first.
        Handler(rig.exo.playbackLooper).post { Thread.sleep(TimeUnit.SECONDS.toMillis(HOLD_S)) }
        answer.countDown()

        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** So that a player which goes on giving commands to a device it has left fails its test. */
    @Test
    fun aCommandGivenToNoCastDeviceFailsTheTest() {
        cast.choose(FakeCastOutput.TELEVISION)
        cast.pause()
        cast.leave()
        val media = CastMedia("https://a.example/x", "audio/aac", "Harbour Jazz", imageUrl = null)
        cast.load(media)
        cast.pause()
        cast.stopMedia()
        cast.setVolume(0.5f)
        assertEquals(listOf("pause", "leave"), cast.calls)
        assertNull(cast.media)

        val error = assertThrows(AssertionError::class.java) { rig.close() }
        val given = "[load Harbour Jazz, pause, stop, volume 0.5]"
        assertTrue(error.message, given in error.message.orEmpty())

        // Closed again after the test, it may say that it meant them.
        cast.expectsNoDevice = true
    }

    private companion object {
        /** How long the playback thread is held, in seconds. */
        const val HOLD_S = 1L

        /**
         * When the rest of the stream comes, in seconds after the first part: once the playback
         * thread runs again, and well within the 5 seconds with no byte after which the stream
         * client ends a connection, since a busy machine makes the wait longer.
         */
        const val REST_S = 2L
    }
}
