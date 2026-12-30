package com.celsoazevedo.radiohz.playback

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.RoomRecordingIndex
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.playback.cast.PhoneCastRelay
import com.celsoazevedo.radiohz.playback.recording.FixtureServer
import com.celsoazevedo.radiohz.playback.recording.MediaStoreRecorder
import com.celsoazevedo.radiohz.playback.recording.PhoneRecordingPlaces
import com.celsoazevedo.radiohz.playback.recording.asset
import com.celsoazevedo.radiohz.playback.recording.recorderScope
import com.celsoazevedo.radiohz.playback.recording.stopAndJoin
import com.celsoazevedo.radiohz.ui.MainActivity
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the JVM cannot prove about the player as it is built (docs/playback.md, player settings,
 * network sources and playing a recording): with the real recorder's audio renderer, Android's own
 * decoder plays a stream through the app's stream client, a chained Ogg Opus stream past each join,
 * and a saved recording from the media store, seeking works there, song information arrives, and
 * Android's audio focus pauses and stops playback.
 *
 * The playback service, its notification and the media session are checked with the whole app (the
 * wholeapp tests).
 */
@RunWith(AndroidJUnit4::class)
class PlaybackDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val tone = adtsTone(seconds = 4)
    private val server = ToneServer(repeated(tone, 15), "audio/aac", "Tone - Test")
    private val songs = mutableListOf<String>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val scope = recorderScope()
    private val recorder =
        MediaStoreRecorder(
            context,
            PhoneRecordingPlaces(context),
            RoomRecordingIndex(database),
            {},
            scope,
        )
    private lateinit var exo: ExoPlayer
    private var screen: ActivityScenario<MainActivity>? = null
    private var inserted: Uri? = null

    @After
    fun tearDown() {
        onMain { exo.release() }
        screen?.close()
        scope.stopAndJoin()
        server.close()
        inserted?.let { context.contentResolver.delete(it, null, null) }
        database.close()
    }

    @Test
    fun aStreamPlaysThroughTheStreamClientWithSongInformation() {
        build()

        onMain {
            exo.setMediaItem(StreamAddress(server.url.toHttpUrl(), hls = false).mediaItem())
            exo.prepare()
            exo.play()
        }

        waitFor("playing") { exo.isPlaying }
        waitFor("a song") { songs.isNotEmpty() }
        assertEquals("Tone - Test", songs.first())
        assertEquals(1, server.requests)
    }

    /**
     * Formats: a chained Ogg Opus stream, three streams of about a second each, two stereo with the
     * same identification header and then a mono one, plays to its end through Android's decoder,
     * which is set up again for the mono stream. Its time runs on across each join without a jump,
     * which the audio output would report as an error.
     */
    @Test
    fun aChainedOggOpusStreamPlaysPastEachJoin() {
        val decoders = FixtureServer().use { playToTheEnd(it.url("/opus-chained.ogg")) }

        assertEquals("Decoders set up: $decoders", 2, decoders.size)
        val position = onMain { exo.currentPosition }
        assertTrue("Position at the end: $position ms", position in 2_900..3_300)
    }

    /**
     * Formats: an Ogg Opus stream cut in the middle of a page and then sent from its start, here
     * where the rest of the page cut short hides the new stream's OpusHead, plays to its end
     * through the decoder it began with, which never gets the headers.
     */
    @Test
    fun anOggOpusStreamPlaysPastACutPage() {
        val opus = asset("opus.ogg")
        val made = mapOf("cut.ogg" to opus.copyOf(OPUS_CUT) + opus)
        val decoders = FixtureServer(made = made).use { playToTheEnd(it.url("/cut.ogg")) }

        assertEquals("Decoders set up: $decoders", 1, decoders.size)
        val position = onMain { exo.currentPosition }
        assertTrue("Position at the end: $position ms", position in 2_900..3_300)
    }

    /**
     * Formats: 24-bit FLAC in blocks of 16,384 samples, whose frames are larger than the buffers
     * Android's decoder has unless told of them, plays whole: Media3 reports each frame that does
     * not fit as an error of the decoder, and goes on in silence.
     */
    @Test
    fun largeFlacFramesArePlayed() {
        val decoders = FixtureServer().use { playToTheEnd(it.url("/flac-big.oga")) }

        assertEquals("Decoders set up: $decoders", 1, decoders.size)
        // 2 seconds at 48 kHz, in blocks of 16,384.
        val queued = onMain { checkNotNull(exo.audioDecoderCounters).queuedInputBufferCount }
        assertTrue("Frames given to the decoder: $queued", queued >= 6)
    }

    /**
     * Plays the stream at [address] to its end, with no error of the player, the decoder or the
     * output, and returns the decoders set up for it.
     */
    private fun playToTheEnd(address: String): List<String> {
        val decoders = CopyOnWriteArrayList<String>()
        val errors = CopyOnWriteArrayList<Exception>()
        build()
        onMain {
            exo.addAnalyticsListener(
                object : AnalyticsListener {
                    override fun onAudioDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long,
                    ) {
                        decoders += decoderName
                    }

                    override fun onAudioSinkError(
                        eventTime: AnalyticsListener.EventTime,
                        audioSinkError: Exception,
                    ) {
                        errors += audioSinkError
                    }

                    override fun onAudioCodecError(
                        eventTime: AnalyticsListener.EventTime,
                        audioCodecError: Exception,
                    ) {
                        errors += audioCodecError
                    }
                },
            )
            exo.setMediaItem(StreamAddress(address.toHttpUrl(), hls = false).mediaItem())
            exo.prepare()
            exo.play()
        }

        waitFor("the end of the stream") {
            exo.playbackState == Player.STATE_ENDED || exo.playerError != null
        }
        assertNull(onMain { exo.playerError })
        assertEquals("Errors of the decoder or the output", listOf<Exception>(), errors.toList())
        return decoders
    }

    /**
     * Playing a recording: from its media store address, by Android's decoder, seeking within it.
     */
    @Test
    fun aSavedRecordingPlaysFromTheMediaStoreAndSeeks() {
        val uri = insertRecording(repeated(tone, 3))
        build()

        onMain {
            exo.setMediaItem(MediaItem.fromUri(uri))
            exo.prepare()
            exo.play()
        }
        waitFor("playing") { exo.isPlaying }
        onMain {
            exo.pause()
            exo.seekTo(8_000)
            exo.play()
        }

        waitFor("playing from 8 seconds") { exo.isPlaying && exo.currentPosition >= 8_000 }
        val duration = onMain { exo.duration }
        assertTrue("Duration $duration", duration in 11_000..13_000)
    }

    /**
     * Network sources: the saved recording source opens nothing but the media store, though the app
     * can read the tone another app's provider serves.
     */
    @Test
    fun anAddressOutsideTheMediaStoreIsRefused() {
        val tone = Uri.parse(ToneProvider.ADDRESS)
        val readable = context.contentResolver.openInputStream(tone)?.use { it.read() != -1 }
        assertEquals(true, readable)
        build()

        onMain {
            exo.setMediaItem(MediaItem.fromUri(tone))
            exo.prepare()
            exo.play()
        }

        waitFor("playing or an error") { exo.isPlaying || exo.playerError != null }
        val causes = generateSequence<Throwable>(onMain { exo.playerError }) { it.cause }.toList()
        assertTrue("$causes", causes.any { it is NotRecordingAddressException })
    }

    /**
     * Player settings: a short focus loss, as a call makes, holds the sound without disconnecting;
     * another app taking focus for good pauses.
     */
    @Test
    fun audioFocusHoldsAndThenPausesPlayback() {
        build()
        onMain {
            exo.setMediaItem(StreamAddress(server.url.toHttpUrl(), hls = false).mediaItem())
            exo.prepare()
            exo.play()
        }
        waitFor("playing") { exo.isPlaying }
        val audio = context.getSystemService(AudioManager::class.java)
        val attributes =
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        val call =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener {}
                .build()

        audio.requestAudioFocus(call)
        waitFor("the call to hold the sound") {
            exo.playbackSuppressionReason ==
                Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        }
        assertTrue(onMain { exo.playWhenReady })
        audio.abandonAudioFocusRequest(call)
        waitFor("playing again") { exo.isPlaying }
        assertEquals(1, server.requests)

        val otherApp =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener {}
                .build()
        audio.requestAudioFocus(otherApp)
        try {
            waitFor("paused") { !exo.playWhenReady }
        } finally {
            audio.abandonAudioFocusRequest(otherApp)
        }
    }

    /**
     * Alarms: a station that plays goes on as its sound moves to the alarm stream and back, many
     * times over. Each move makes one output, which Android accepts, and the player never leaves
     * its playing state for it.
     */
    @Test
    fun aStationPlaysOnAsItsSoundMovesToTheAlarmStreamAndBack() {
        val outputs = CopyOnWriteArrayList<AudioSink.AudioTrackConfig>()
        val problems = CopyOnWriteArrayList<String>()
        val audio = context.getSystemService(AudioManager::class.java)
        ToneServer(repeated(tone, 45), "audio/aac", "Tone - Test").use { long ->
            build()
            onMain {
                exo.setMediaItem(StreamAddress(long.url.toHttpUrl(), hls = false).mediaItem())
                exo.prepare()
                exo.play()
            }
            waitFor("playing") { exo.isPlaying && usages(audio) == listOf(C.USAGE_MEDIA) }
            onMain {
                exo.addAnalyticsListener(
                    object : AnalyticsListener {
                        override fun onAudioTrackInitialized(
                            eventTime: AnalyticsListener.EventTime,
                            audioTrackConfig: AudioSink.AudioTrackConfig,
                        ) {
                            outputs += audioTrackConfig
                        }

                        override fun onAudioSinkError(
                            eventTime: AnalyticsListener.EventTime,
                            audioSinkError: Exception,
                        ) {
                            problems += "$audioSinkError"
                        }

                        override fun onIsPlayingChanged(
                            eventTime: AnalyticsListener.EventTime,
                            isPlaying: Boolean,
                        ) {
                            problems += "isPlaying: $isPlaying"
                        }
                    },
                )
            }

            repeat(MOVES) { move ->
                val toAlarm = move % 2 == 0
                val stream = if (toAlarm) ALARM_AUDIO else MEDIA_AUDIO
                onMain { exo.moveSoundTo(stream, !toAlarm, audio.generateAudioSessionId()) }
                waitFor("the sound on ${stream.usage}, move $move") {
                    usages(audio) == listOf(stream.usage)
                }
                Thread.sleep(200)
            }
        }

        assertEquals(listOf<String>(), problems.toList())
        assertEquals("One output for each move", MOVES, outputs.size)
    }

    /** What the sound now playing on the phone is for (`AudioAttributes.USAGE_...`). */
    private fun usages(audio: AudioManager): List<Int> =
        audio.activePlaybackConfigurations.map { it.audioAttributes.usage }

    /**
     * Builds the player, with the app's screen open: from Android 15 an app gets audio focus only
     * while it is on screen or runs a foreground service, and the player plays only with focus.
     */
    private fun build() {
        screen = ActivityScenario.launch(MainActivity::class.java)
        buildPlayer()
    }

    private fun buildPlayer() = onMain {
        val clients =
            HttpClientFactory(
                { "RadioHz/test" },
                Dns { listOf(InetAddress.getByName("127.0.0.1")) },
                InetAddress::isLoopbackAddress,
            )
        exo =
            buildExoPlayer(
                context,
                recorder,
                StreamConnections(clients.streamClient()),
                StationLoadControl(),
                PhoneCastRelay(context),
            )
        exo.addListener(
            object : Player.Listener {
                override fun onMetadata(metadata: Metadata) {
                    songText(metadata)?.takeIf { it.isNotEmpty() }?.let { songs += it }
                }
            },
        )
    }

    /** Saves [bytes] as the recorder would: a published AAC file in Music/RadioHz. */
    private fun insertRecording(bytes: ByteArray): Uri {
        val values =
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "radiohz-test-${System.nanoTime()}.aac")
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/aac")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/RadioHz")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        val resolver = context.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values))
        inserted = uri
        checkNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
            null,
            null,
        )
        return uri
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /** Waits up to 20 seconds for [condition], then fails naming [what] and the player's error. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!onMain(condition)) {
            if (System.currentTimeMillis() > end) {
                throw AssertionError(
                    "After 20 seconds, still waiting for: $what",
                    onMain { exo.playerError },
                )
            }
            Thread.sleep(50)
        }
    }

    private fun repeated(bytes: ByteArray, times: Int): ByteArray =
        ByteArray(bytes.size * times) { bytes[it % bytes.size] }
}

/** Where the tone's first page of audio lacks its last 46 bytes, one less than OpusHead's page. */
private const val OPUS_CUT = 9_920

/** How many times the sound changes stream, there and back in turn. */
private const val MOVES = 40
