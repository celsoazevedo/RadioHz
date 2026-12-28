package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.test.utils.CapturingAudioSink
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.TestMediaStore
import com.celsoazevedo.radiohz.playback.recording.AdtsConfig
import com.celsoazevedo.radiohz.playback.recording.AdtsWriter
import com.celsoazevedo.radiohz.playback.recording.Codecs
import com.celsoazevedo.radiohz.playback.recording.RealRecorder
import com.celsoazevedo.radiohz.playback.recording.StreamWriter
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * docs/playback.md, casting a saved recording: a device that takes 20 seconds to ask for its
 * stream, as a television in standby, is sent the recording from where the stream begins. The real
 * relay serves what the real player reads, at the pace of an output that plays ([PacedOutput]), to
 * a device on this machine.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class CastSavedRecordingLateTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val folder = createTempDirectory("recordings").toFile()
    private val cast = FakeCastOutput()

    /** The number of the frame the relay converted last. */
    @Volatile private var converted = 0
    private val relay =
        PhoneCastRelay(
            { PhoneAddress("lo", it, 8) },
            { _, _ -> converter() },
            { Codecs(emptySet(), mapOf(ConvertedFormat.Aac to "aac-encoder")) },
        )
    private val output = PacedOutput()
    private val real = RealRecorder(audioSink = { output })
    private val rig = PlayerRig(cast, relay, makeRecorder = real::make)
    private val player = rig.player
    private val clients = mutableListOf<RelayClient>()

    init {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
        rig.settings.settings.update { it.copy(castFormat = CastFormat.Aac) }
    }

    @After
    fun tearDown() {
        TestMediaStore.files.clear()
        folder.deleteRecursively()
        relay.stop()
        clients.forEach { it.close() }
        rig.close()
        real.close()
    }

    @Test
    fun aDeviceThatAsksLateIsSentTheRecordingFromItsPosition() {
        cast.choose(FakeCastOutput.TELEVISION)
        rig.passTime(0)
        player.playRecording(saveRecording())
        assertEquals("From its start", 0, firstFrameSentLate())

        player.seekTo(60.seconds)
        assertFrameAt(60_000, firstFrameSentLate())

        player.pause()
        rig.runUntilMedia3HasHandledItsCommands()
        val pausedMs = rig.exo.currentPosition
        assertTrue("It played after the seek", pausedMs > 60_000)
        player.play()
        assertFrameAt(pausedMs, firstFrameSentLate())
    }

    /** As DLNA devices do: HEAD, which gets no sound, does not start the recording. */
    @Test
    fun aDeviceThatLooksAtTheStreamLongBeforeItAsksIsSentTheRecordingFromItsStart() {
        cast.choose(FakeCastOutput.RECEIVER)
        rig.passTime(0)
        player.playRecording(saveRecording())
        assertEquals(0, firstFrameSentLate(looksFirst = true))
    }

    /**
     * The number of the first frame that a device is sent which asks 20 seconds after it was given
     * the stream; the Cast client is connecting to it until then. One that [looksFirst] asks for
     * the stream's head alone as it is given it.
     */
    private fun firstFrameSentLate(looksFirst: Boolean = false): Int {
        cast.media = null
        cast.state.update { it.copy(link = CastLink.Connecting) }
        rig.runUntil { cast.media != null }
        if (looksFirst) {
            val looking = RelayClient(checkNotNull(cast.media).url).also { clients += it }
            assertEquals("HTTP/1.1 200 OK", looking.ask("HEAD")[0])
        }
        // Media3's clock moves by itself, at the pace its playback thread works.
        val askedAtMs = rig.mediaClock.elapsedRealtime() + LATE_MS
        rig.runUntil { rig.mediaClock.elapsedRealtime() >= askedAtMs }
        rig.passTime(LATE_MS)
        // The relay converts in real time, which Media3's clock runs ahead of.
        waitUntil("what the phone played is converted") {
            converted * FRAME_MS >= rig.exo.currentPosition
        }
        val url = checkNotNull(cast.media).url
        cast.state.update { it.copy(link = CastLink.Connected) }
        // Until the device has its first frame, which it may take long to read on a busy machine
        // while Media3's clock runs, the phone plays less than what a device is given at first.
        output.mostUs = START_US / 2
        val device = RelayClient(url).also { clients += it }
        val first = CompletableFuture.supplyAsync {
            device.ask()
            numberOf(device.frame())
        }
        rig.runUntil { first.isDone }
        output.mostUs = Long.MAX_VALUE
        rig.runUntilStatus(PlayerStatus.Playing)
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)
        return first.get()
    }

    /** Within a tenth of a second: a frame lasts 23 ms, and a seek lands on one. */
    private fun assertFrameAt(positionMs: Long, frame: Int) {
        val frameMs = frame * FRAME_MS
        assertTrue(
            "$frameMs ms, not $positionMs",
            frameMs in positionMs - 100.0..positionMs + 100.0,
        )
    }

    /** Stores five minutes of AAC, whose frames hold their numbers, and returns its ID. */
    private fun saveRecording(): Long {
        val bytes = ByteArrayOutputStream()
        val writer = adtsWriter()
        val frames = (300_000 / FRAME_MS).toInt()
        repeat(frames) { writer.write(ByteBuffer.allocate(200).putInt(it).array(), bytes) }
        val file = File(folder, "8.aac").apply { writeBytes(bytes.toByteArray()) }
        val uri = "content://media/external/audio/media/8"
        TestMediaStore.files[uri] = file
        rig.recordings.put(
            SampleData.recordingAac.copy(
                id = 8,
                duration = 300.seconds,
                sizeBytes = file.length(),
                format = RecordingFormat.Aac,
                uri = uri,
            ),
        )
        return 8
    }

    /** Stands in for the conversion: puts each frame, as it is, behind an ADTS header. */
    private fun converter(): StreamWriter {
        val writer = adtsWriter()
        return object : StreamWriter by writer {
            override fun write(frame: ByteArray, output: OutputStream) {
                writer.write(frame, output)
                converted = numberOf(frame)
            }
        }
    }

    private fun adtsWriter() =
        AdtsWriter(AdtsConfig(objectType = 2, samplingIndex = 4, channelConfig = 2))

    private fun numberOf(frame: ByteArray) = ByteBuffer.wrap(frame).getInt()

    private companion object {
        /** An AAC frame at 44.1 kHz. */
        const val FRAME_MS = 1024.0 / 44.1
        const val LATE_MS = 20_000L
    }
}

/**
 * An output that plays as a phone's does: it takes sound only half a second ahead of what it plays,
 * paused too, and its position moves on with Media3's clock while it plays, never past the sound it
 * has.
 */
@OptIn(UnstableApi::class)
private class PacedOutput : ForwardingAudioSink(CapturingAudioSink.create()) {
    private lateinit var mediaClock: Clock
    private var playing = false

    /** The position when the output last played, paused or was flushed, and the time then. */
    private var baseUs: Long? = null
    private var baseAtUs = 0L
    private var takenUs = 0L

    /** How far it plays from there at most. */
    @Volatile var mostUs = Long.MAX_VALUE

    override fun setClock(clock: Clock) {
        mediaClock = clock
        super.setClock(clock)
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (baseUs == null) baseHere(presentationTimeUs)
        if (presentationTimeUs > positionUs() + AHEAD_US) return false
        takenUs = presentationTimeUs
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
        if (baseUs == null) AudioSink.CURRENT_POSITION_NOT_SET else positionUs()

    override fun play() {
        if (baseUs != null) baseHere(positionUs())
        playing = true
        super.play()
    }

    override fun pause() {
        if (baseUs != null) baseHere(positionUs())
        playing = false
        super.pause()
    }

    override fun flush() {
        baseUs = null
        super.flush()
    }

    override fun hasPendingData(): Boolean = baseUs != null

    private fun positionUs(): Long {
        val base = checkNotNull(baseUs)
        if (!playing) return base
        val playedUs = (nowUs() - baseAtUs).coerceAtMost(mostUs)
        return (base + playedUs).coerceIn(base, maxOf(base, takenUs))
    }

    private fun baseHere(positionUs: Long) {
        baseUs = positionUs
        baseAtUs = nowUs()
    }

    private fun nowUs() = mediaClock.elapsedRealtime() * 1000

    private companion object {
        const val AHEAD_US = 500_000L
    }
}
