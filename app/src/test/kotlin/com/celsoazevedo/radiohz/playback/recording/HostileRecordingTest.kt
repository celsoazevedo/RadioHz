package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.MimeTypes
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.FIRST_WAIT_MS
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.badOggCrcs
import com.celsoazevedo.radiohz.playback.damagedAdtsHeaders
import com.celsoazevedo.radiohz.playback.damagedFlac
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.mp3InChannelMode
import com.celsoazevedo.radiohz.playback.noise
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.playback.truncatedMp3Frames
import com.celsoazevedo.radiohz.playback.withHeadersRepeated
import com.celsoazevedo.radiohz.testing.NoEscapes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, recording and ending a recording, with broken audio from a station's server:
 * each case is recorded across a reconnect, copied as Automatic copies it, and converted, and
 * neither fails the app. A copy holds only whole frames, as Media3's readers found them, so that it
 * plays, and ends with Stop, or where the stream changes its format: then the recording goes on
 * converted in one more file, and the user is told; a broken stream brings no other message. A
 * conversion here has Robolectric's codecs, which give nothing, so it leaves no file and no row, as
 * a recording that stops before any audio reaches it. What the phone's own codecs make of broken
 * audio is for the emulator (`HostileStreamsDeviceTest`).
 */
@RunWith(AndroidJUnit4::class)
class HostileRecordingTest {
    @get:Rule(order = 0) val escapes = NoEscapes()

    @get:Rule(order = 1)
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val settings = MutableStateFlow(Settings())
    private val phone =
        Codecs(
            setOf(
                MimeTypes.AUDIO_MPEG,
                MimeTypes.AUDIO_AAC,
                MimeTypes.AUDIO_OPUS,
                MimeTypes.AUDIO_VORBIS,
                MimeTypes.AUDIO_FLAC,
            ),
            ConvertedFormat.entries.associateWith { "c2.android.${it.name}.encoder" },
        )
    private val real = RealRecorder(settings = settings, codecs = phone)
    private val rig = PlayerRig(real::make)
    private val mp3 = fixture("mp3-44k.mp3")

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    @Test fun mp3ThenNoise() = assertRecorded(mp3 + noise(64 * 1024), "audio/mpeg")

    @Test fun mp3ThenNoiseConverted() = assertConverted(mp3 + noise(64 * 1024), "audio/mpeg")

    @Test
    fun truncatedMp3Frames() =
        assertRecorded(truncatedMp3Frames(repeated(mp3, 2), every = 10), "audio/mpeg")

    @Test
    fun truncatedMp3FramesConverted() =
        assertConverted(truncatedMp3Frames(repeated(mp3, 2), every = 10), "audio/mpeg")

    @Test
    fun mp3SampleRateChanges() =
        assertRecorded(sampleRateChanging(), "audio/mpeg", changesFormat = true)

    @Test fun mp3SampleRateChangesConverted() = assertConverted(sampleRateChanging(), "audio/mpeg")

    @Test fun mp3ChannelsChange() = assertRecorded(channelsChanging(), "audio/mpeg")

    @Test fun mp3ChannelsChangeConverted() = assertConverted(channelsChanging(), "audio/mpeg")

    @Test fun damagedAdtsHeaders() = assertRecorded(damagedAdts(), "audio/aac")

    @Test fun damagedAdtsHeadersConverted() = assertConverted(damagedAdts(), "audio/aac")

    @Test
    fun aacRateAndChannelsChange() = assertRecorded(aacChange(), "audio/aac", changesFormat = true)

    @Test fun aacRateAndChannelsChangeConverted() = assertConverted(aacChange(), "audio/aac")

    @Test fun oggWithBadCrcs() = assertRecorded(badOggCrcs(fixture("opus.ogg")), "audio/ogg")

    @Test
    fun oggWithBadCrcsConverted() = assertConverted(badOggCrcs(fixture("opus.ogg")), "audio/ogg")

    @Test
    fun opusHeadersRepeated() =
        assertRecorded(withHeadersRepeated(fixture("opus.ogg")), "audio/ogg")

    @Test
    fun opusHeadersRepeatedConverted() =
        assertConverted(withHeadersRepeated(fixture("opus.ogg")), "audio/ogg")

    @Test
    fun chainedOggOfMixedCodecs() = assertRecorded(mixedOgg(), "audio/ogg", changesFormat = true)

    @Test fun chainedOggOfMixedCodecsConverted() = assertConverted(mixedOgg(), "audio/ogg")

    @Test fun damagedFlac() = assertRecorded(damagedFlac(fixture("flac.flac")), "audio/flac")

    @Test
    fun damagedFlacConverted() = assertConverted(damagedFlac(fixture("flac.flac")), "audio/flac")

    /** A stream that ends after 3 seconds, again at each reconnect: the same file goes on. */
    @Test fun aStreamThatEndsSoon() = assertRecorded(fixture("lc.aac"), "audio/aac")

    @Test fun aStreamThatEndsSoonConverted() = assertConverted(fixture("lc.aac"), "audio/aac")

    private fun sampleRateChanging() = mp3 + fixture("mp3-22k.mp3") + mp3

    private fun channelsChanging() = mp3 + mp3InChannelMode(mp3, mode = 3) + mp3

    private fun damagedAdts() = damagedAdtsHeaders(repeated(fixture("lc.aac"), 2))

    private fun aacChange() = fixture("lc.aac") + fixture("hev2.aac") + fixture("lc.aac")

    private fun mixedOgg() = fixture("opus.ogg") + fixture("vorbis.ogg") + fixture("flac.oga")

    /**
     * Records [stream], served as [type], as Automatic copies it, across a reconnect: the file
     * holds only whole frames, all its bytes, and its duration is theirs. Where the stream
     * [changesFormat], that file ends there, and one more is in progress until Stop, converted.
     */
    private fun assertRecorded(
        stream: ByteArray,
        type: String,
        changesFormat: Boolean = false,
    ) {
        val recording = checkNotNull(record(stream, type, files = if (changesFormat) 2 else 1))
        val bytes = real.files.bytes(recording.uri)
        val whole = wholeFrames(bytes.inputStream(), recording.format)

        assertEquals("Whole frames", bytes.size.toLong(), whole.bytes)
        assertEquals(bytes.size.toLong(), recording.sizeBytes)
        assertEquals(whole.durationUs, recording.duration.inWholeMicroseconds)
    }

    /**
     * Records [stream], served as [type], converted: Robolectric's codecs give nothing, so no audio
     * reaches the file before Stop, and it goes, with its row.
     */
    private fun assertConverted(stream: ByteArray, type: String) {
        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        // What the phone's codecs offer is read once, as a station first plays; read it now, so
        // that the recording converts.
        runBlocking { rig.recorder.convertedFormats() }

        assertEquals(null, record(stream, type, files = 1))
    }

    /**
     * Plays [stream] as [type] until it can be recorded, records it through the end of its first
     * connection and of the second, in [files] files, then stops, and returns the first file's row,
     * if any. The user is told only where the recording went on converted, in a second file.
     */
    private fun record(stream: ByteArray, type: String, files: Int): Recording? {
        rig.server.answer(PATH, audio(stream, type))
        rig.play(rig.station(PATH))
        val inProgress = rig.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStopped(PATH, requests = 2)
        rig.runUntil { rig.recordings.current.size == files }
        assertEquals(RecordingState.InProgress, rig.player.state.value.recording)
        rig.player.stopRecording()
        rig.runUntil { rig.recordings.current.none { it.inProgress } }

        assertEquals(RecordingState.Available, rig.player.state.value.recording)
        val told = setOf(PlayerMessage.FormatChangesConverted).takeIf { files > 1 }.orEmpty()
        assertEquals(told, rig.player.messages.value)
        // What was converted has gone, with its row.
        assertTrue(rig.recordings.current.all { it.id == inProgress.id })
        return rig.recordings.current.singleOrNull().also {
            if (it == null) assertTrue("The file is gone", !real.files.exists(inProgress.uri))
        }
    }

    private companion object {
        const val PATH = "/live"
    }
}
