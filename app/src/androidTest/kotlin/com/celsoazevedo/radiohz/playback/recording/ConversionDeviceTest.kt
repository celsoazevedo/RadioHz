package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.media.MediaCodecList
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.RoomRecordingIndex
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.StationLoadControl
import com.celsoazevedo.radiohz.playback.StreamAddress
import com.celsoazevedo.radiohz.playback.StreamConnections
import com.celsoazevedo.radiohz.playback.buildExoPlayer
import com.celsoazevedo.radiohz.playback.cast.PhoneCastRelay
import com.celsoazevedo.radiohz.playback.mediaItem
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, conversion, on Android 10 and 16, with the phone's own codecs: the recorder, in
 * the player as it is built, converts a local stream to each converted format; Android's own
 * decoder plays each file at the rate and with the channels expected, for the stored duration; the
 * app's player seeks in it; and recovery finds its whole frames once it is cut short. A copy of
 * each file is left in the app's own external files folder (`converted/`), for checking on a
 * computer; it goes when the app is uninstalled.
 */
@RunWith(AndroidJUnit4::class)
class ConversionDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val index = RoomRecordingIndex(database)
    private val files = MediaStoreFiles(context)
    private val messages = CopyOnWriteArrayList<PlayerMessage>()
    private val server = FixtureServer(times = 3)
    private val station = deviceStation()
    private val scope = recorderScope()
    private val settings = MutableStateFlow(Settings())
    private val recorder =
        MediaStoreRecorder(
            context,
            PhoneRecordingPlaces(context),
            index,
            { messages += it },
            scope,
            settings = settings,
        )
    private lateinit var exo: ExoPlayer

    init {
        runBlocking { database.stationDao().upsert(listOf(station.toEntity())) }
        val clients =
            HttpClientFactory(
                { "RadioHz/test" },
                Dns { listOf(InetAddress.getByName("127.0.0.1")) },
                InetAddress::isLoopbackAddress,
            )
        onMain {
            exo =
                buildExoPlayer(
                    context,
                    recorder,
                    StreamConnections(clients.streamClient()),
                    StationLoadControl(),
                    PhoneCastRelay(context),
                )
        }
    }

    @After
    fun tearDown() {
        onMain { exo.release() }
        scope.stopAndJoin()
        server.close()
        runBlocking { index.recordings.first() }.forEach { files.delete(it.uri) }
        database.close()
    }

    /** The phone's audio codecs, for the record; and the three encoders every version has. */
    @Test
    fun thePhoneHasAnEncoderForEachConvertedFormat() {
        MediaCodecList(MediaCodecList.REGULAR_CODECS)
            .codecInfos
            .filter { info -> info.supportedTypes.any { it.startsWith("audio/") } }
            .forEach { info ->
                val kind = if (info.isEncoder) "encoder" else "decoder"
                Log.i(TAG, "$kind ${info.name}: ${info.supportedTypes.joinToString()}")
            }
        val formats = runBlocking { recorder.convertedFormats() }
        Log.i(TAG, "Converted formats: $formats")
        assertEquals(ConvertedFormat.entries, formats)
    }

    /** MP3 at 44.1 kHz to Opus: resampled to 48 kHz. */
    @Test fun mp3ToOpus() = convert("/mp3-44k.mp3", ConvertedFormat.Opus, 48_000, 2)

    /** Mono stays mono. */
    @Test fun monoMp3ToOpus() = convert("/mp3-22k.mp3", ConvertedFormat.Opus, 48_000, 1)

    @Test fun mp3ToAac() = convert("/mp3-44k.mp3", ConvertedFormat.Aac, 44_100, 2)

    @Test fun mp3ToFlac() = convert("/mp3-44k.mp3", ConvertedFormat.Flac, 44_100, 2)

    @Test fun aacToFlac() = convert("/lc.aac", ConvertedFormat.Flac, 44_100, 2)

    @Test fun opusToAac() = convert("/opus.ogg", ConvertedFormat.Aac, 48_000, 2)

    /**
     * HE-AAC in ADTS names only its core, at half the rate: Android's decoder may start there and
     * change its output once it finds the extra layers; the encoder takes what it settles on.
     */
    @Test fun heAacToOpus() = convert("/he.aac", ConvertedFormat.Opus, 48_000, 2)

    /** HE-AAC v2: a mono core, which the decoder makes stereo. */
    @Test fun heAacV2ToFlac() = convert("/hev2.aac", ConvertedFormat.Flac, 44_100, 2)

    /**
     * AAC whose rate and channels change within one connection, 44.1 kHz stereo to 48 kHz mono and
     * back, three times over: one file, the decoder set up again at each change, and the 48 kHz
     * mono resampled and mixed to the encoder's 44.1 kHz stereo.
     */
    @Test
    fun anAacFormatChangeGoesOnInOneFile() =
        convert("/aac-change.aac", ConvertedFormat.Aac, 44_100, 2)

    /**
     * Automatic: PCM, which no writer holds, is converted, here to the default, Opus, and the user
     * is told so as the station's first recording starts (docs/playback.md, messages).
     */
    @Test
    fun pcmIsConvertedUnderAutomatic() =
        convert(
            "/pcm.wav",
            ConvertedFormat.Opus,
            48_000,
            2,
            always = false,
            told = PlayerMessage.ConvertedToOpus,
        )

    /**
     * Six channels are mixed down to stereo; AAC keeps the 16 kHz rate. Automatic, so the user is
     * told the recording is converted to AAC.
     */
    @Test
    fun surroundIsMixedDownToStereo() =
        convert(
            "/pcm-51.wav",
            ConvertedFormat.Aac,
            16_000,
            2,
            always = false,
            told = PlayerMessage.ConvertedToAac,
        )

    private fun convert(
        path: String,
        target: ConvertedFormat,
        rate: Int,
        channels: Int,
        always: Boolean = true,
        told: PlayerMessage? = null,
    ) {
        settings.value =
            Settings(
                recordingConversion =
                    if (always) RecordingConversion.AlwaysConvert
                    else RecordingConversion.Automatic,
                convertedFormat = target,
            )
        runBlocking { recorder.convertedFormats() }
        onMain {
            exo.setMediaItem(StreamAddress(server.url(path).toHttpUrl(), false).mediaItem())
            exo.prepare()
            exo.play()
        }
        waitFor { recorder.state.value == RecordingState.Available }
        onMain { recorder.start(station) }
        waitFor { rows().any { it.inProgress } }
        waitFor(timeoutMs = 60_000) { onMain { exo.playbackState } == Player.STATE_ENDED }
        onMain { recorder.stop() }
        waitFor { rows().none { it.inProgress } }
        assertEquals(listOfNotNull(told), messages.toList())

        val recording = rows().single()
        val format =
            when (target) {
                ConvertedFormat.Opus -> RecordingFormat.Opus
                ConvertedFormat.Aac -> RecordingFormat.Aac
                ConvertedFormat.Flac -> RecordingFormat.Flac
            }
        assertEquals(format, recording.format)
        val bytes =
            checkNotNull(context.contentResolver.openInputStream(recording.uri.toUri())).use {
                it.readBytes()
            }
        assertEquals(bytes.size.toLong(), recording.sizeBytes)
        keep(path, target, bytes)

        val decoded = decode(context, recording.uri.toUri())
        Log.i(
            TAG,
            "$path to $target: stored ${recording.duration}, decoded ${decoded.durationUs} us, " +
                "${decoded.sampleRate} Hz, ${decoded.channels} channels, ${bytes.size} bytes",
        )
        assertEquals(rate, decoded.sampleRate)
        assertEquals(channels, decoded.channels)
        // The encoder's own delay and its last frame, padded, are in the file: AAC's 2,048
        // samples of delay or so are not marked in ADTS; Opus's pre-skip is taken off.
        val storedUs = recording.duration.inWholeMicroseconds
        val slackUs = SLACK_FRAMES * frameUs(target, rate)
        assertTrue(
            "Decoded ${decoded.durationUs} us, stored $storedUs us",
            decoded.durationUs in storedUs - frameUs(target, rate)..storedUs + slackUs,
        )
        assertTrue("Over a second: $storedUs us", storedUs > 1_000_000)

        assertRecoveryFindsItsWholeFrames(bytes, format, storedUs)
        assertPlaysAndSeeks(recording)
    }

    /** A file cut part-way through a frame keeps its whole frames, and their duration. */
    private fun assertRecoveryFindsItsWholeFrames(
        bytes: ByteArray,
        format: RecordingFormat,
        storedUs: Long,
    ) {
        val cut = bytes.copyOf(bytes.size * 3 / 4 + 1)
        val whole = wholeFrames(cut.inputStream(), format)
        assertTrue("Whole frames: ${whole.bytes} of ${cut.size}", whole.bytes in 1 until cut.size)
        assertTrue(
            "Duration: ${whole.durationUs} of $storedUs",
            whole.durationUs in 1 until storedUs,
        )
    }

    private fun assertPlaysAndSeeks(recording: Recording) {
        onMain {
            exo.setMediaItem(MediaItem.fromUri(recording.uri))
            exo.prepare()
        }
        waitFor { onMain { exo.playbackState } == Player.STATE_READY }
        val halfway = recording.duration.inWholeMilliseconds / 2
        assertTrue("Seekable", onMain { exo.isCurrentMediaItemSeekable })
        onMain {
            exo.seekTo(halfway)
            exo.play()
        }
        waitFor { onMain { exo.isPlaying && exo.currentPosition >= halfway } }
        onMain { exo.stop() }
    }

    private fun keep(path: String, target: ConvertedFormat, bytes: ByteArray) {
        val folder = File(context.getExternalFilesDir(null), "converted").apply { mkdirs() }
        val name = path.trim('/').replace('/', '_').substringBeforeLast('.')
        File(folder, "$name-to-${target.name.lowercase()}.${target.extension}").writeBytes(bytes)
    }

    private fun rows(): List<Recording> = runBlocking { index.recordings.first() }

    private val ConvertedFormat.extension: String
        get() =
            when (this) {
                ConvertedFormat.Opus -> "opus"
                ConvertedFormat.Aac -> "aac"
                ConvertedFormat.Flac -> "flac"
            }

    /** One encoded frame's length: Opus 20 ms, AAC 1,024 samples, FLAC 4,096. */
    private fun frameUs(target: ConvertedFormat, rate: Int): Long =
        when (target) {
            ConvertedFormat.Opus -> 20_000
            ConvertedFormat.Aac -> 1_024 * 1_000_000L / rate
            ConvertedFormat.Flac -> 4_096 * 1_000_000L / rate
        }
}

/** Frames of the encoder's delay and padding a decoder may play beyond the stored duration. */
private const val SLACK_FRAMES = 4

private const val TAG = "ConversionDeviceTest"
