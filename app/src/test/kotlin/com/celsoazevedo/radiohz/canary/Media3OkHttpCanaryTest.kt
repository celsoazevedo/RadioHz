package com.celsoazevedo.radiohz.canary

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.robolectric.CapturingRenderersFactory
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.TEST_USER_AGENT
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttp
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Canary: Media3's OkHttp data source (built against OkHttp 4) plays through OkHttp 5, with the
 * stream client from the app's client factory. A local server sends a short generated WAV tone;
 * ExoPlayer under Robolectric must find the audio track, reach STATE_READY and play to the end.
 */
@RunWith(AndroidJUnit4::class)
class Media3OkHttpCanaryTest {
    private val server = MockWebServer()
    private val requests = mutableListOf<RecordedRequest>()

    @Before
    fun startServer() {
        val wav = toneWav()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    synchronized(requests) { requests += request }
                    return MockResponse.Builder()
                        .addHeader("Content-Type", "audio/wav")
                        .body(Buffer().write(wav))
                        .build()
                }
            }
        server.start()
    }

    @After
    fun stopServer() {
        server.close()
    }

    @Test
    fun exoPlayerGetsReadyThroughOkHttp5() {
        assertTrue("OkHttp ${OkHttp.VERSION} is not version 5", OkHttp.VERSION.startsWith("5."))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataSourceFactory = OkHttpDataSource.Factory(testHttpClientFactory().streamClient())
        // Robolectric has no audio output. The capturing renderers and an auto-advancing clock from
        // Media3's test utilities stand in for it, as in Media3's own playback tests.
        val clock = FakeClock(/* isAutoAdvancing= */ true)
        val player =
            ExoPlayer.Builder(context, CapturingRenderersFactory(context, clock))
                .setClock(clock)
                .setMediaSourceFactory(ProgressiveMediaSource.Factory(dataSourceFactory))
                .build()
        try {
            player.setMediaItem(MediaItem.fromUri(server.url("/tone.wav").toString()))
            player.prepare()

            TestPlayerRunHelper.advance(player).untilState(Player.STATE_READY)

            val audio = player.currentTracks.groups.single().getTrackFormat(0)
            assertEquals(MimeTypes.AUDIO_RAW, audio.sampleMimeType)
            assertEquals(SAMPLE_RATE, audio.sampleRate)
            val first = synchronized(requests) { requests.first() }
            assertEquals("/tone.wav", first.url.encodedPath)
            assertEquals(TEST_USER_AGENT, first.headers["User-Agent"])

            // Playing to the end proves the whole response body was read through OkHttp.
            TestPlayerRunHelper.play(player).untilState(Player.STATE_ENDED)
        } finally {
            player.release()
        }
    }

    /** One second of a 440 Hz sine tone: 16-bit mono PCM in a WAV container. */
    private fun toneWav(): ByteArray {
        val samples = SAMPLE_RATE
        val dataSize = samples * 2
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        buffer.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
        buffer.put("data".toByteArray()).putInt(dataSize)
        repeat(samples) { i ->
            val value = 8000 * kotlin.math.sin(2 * Math.PI * 440 * i / SAMPLE_RATE)
            buffer.putShort(value.toInt().toShort())
        }
        return buffer.array()
    }

    private companion object {
        const val SAMPLE_RATE = 8000
    }
}
