package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
    private val server =
        FixtureServer(times = 3, made = mapOf(PCM_24_BIT to pcmOf24Bits(asset("pcm.wav"))))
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
     * 24-bit FLAC, which Android's decoder gives as 24-bit samples on newer versions, in frames
     * larger than the buffers it has unless told of them.
     */
    @Test fun flacOf24BitsToOpus() = convert(FLAC_24_BIT, ConvertedFormat.Opus, 48_000, 2)

    @Test fun flacOf24BitsToAac() = convert(FLAC_24_BIT, ConvertedFormat.Aac, 48_000, 2)

    @Test fun flacOf24BitsToFlac() = convert(FLAC_24_BIT, ConvertedFormat.Flac, 48_000, 2)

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
     * 24-bit PCM, whose samples the decoder is to take as the 24-bit ones they are, 2 seconds.
     * Android has a name for that encoding from version 12.
     */
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    fun pcmOf24BitsKeepsItsLength() {
        convert("/$PCM_24_BIT", ConvertedFormat.Opus, 48_000, 2)
        assertEquals(2_000L, rows().single().duration.inWholeMilliseconds)
    }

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
        val frameUs = frameUs(target, rate)
        val lengthsUs = storedUs - frameUs..storedUs + SLACK_FRAMES * frameUs
        assertTrue(
            "Decoded ${decoded.durationUs} us, stored $storedUs us",
            decoded.durationUs in lengthsUs,
        )
        assertTrue("Over a second: $storedUs us", storedUs > 1_000_000)

        val whole = wholeFrames(bytes.inputStream(), format)
        assertEquals(bytes.size.toLong(), whole.bytes)
        assertTrue("Frames: ${whole.durationUs} us of $storedUs", whole.durationUs in lengthsUs)
        assertRecoveryFindsItsWholeFrames(bytes, format, whole.durationUs, frameUs)
        assertPlaysAndSeeks(recording)
    }

    /**
     * A file cut part-way through its last frame, or Ogg page, loses that one alone, and its
     * duration. The cut is made there because a page can be most of the file: the writer puts what
     * has waited in as few as it can. It takes the last byte that is not 0, and any after it: a
     * FLAC frame ends where its CRC-16 checks, and one that ends in 0 checks without that byte too.
     */
    private fun assertRecoveryFindsItsWholeFrames(
        bytes: ByteArray,
        format: RecordingFormat,
        wholeUs: Long,
        frameUs: Long,
    ) {
        val cut = bytes.copyOf(bytes.indexOfLast { it != 0.toByte() })
        val whole = wholeFrames(cut.inputStream(), format)
        assertTrue("Whole frames: ${whole.bytes} of ${cut.size}", whole.bytes in 1 until cut.size)
        val most = if (format == RecordingFormat.Opus) PAGE_PACKETS else 1
        // Each duration is rounded down to a microsecond.
        assertTrue(
            "Duration: ${whole.durationUs} of $wholeUs",
            whole.durationUs > 0 && wholeUs - whole.durationUs in 1..most * frameUs + 1,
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

/** [wav], 16-bit PCM as the fixtures' script makes it, as 24-bit PCM. */
private fun pcmOf24Bits(wav: ByteArray): ByteArray {
    val header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    // The format chunk, from 12, is 24 bytes with its header, and the data chunk ends the file.
    val dataAt = (36 until wav.size).first { header.getInt(it) == DATA_CHUNK } + 8
    val count = (wav.size - dataAt) / 2
    val channels = header.getShort(22)
    val rate = header.getInt(24)
    return ByteBuffer.allocate(44 + count * 3)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(wav, 0, 4)
        .putInt(36 + count * 3)
        .put(wav, 8, 14)
        .putShort(channels)
        .putInt(rate)
        .putInt(rate * channels * 3)
        .putShort((channels * 3).toShort())
        .putShort(24)
        .putInt(DATA_CHUNK)
        .putInt(count * 3)
        .also { all ->
            repeat(count) { all.put(0).put(wav, dataAt + it * 2, 2) }
        }
        .array()
}

/** `data`, little-endian. */
private const val DATA_CHUNK = 0x61746164

private const val PCM_24_BIT = "pcm-24.wav"

/** Frames of the encoder's delay and padding a decoder may play beyond the stored duration. */
private const val SLACK_FRAMES = 4

/** The most packets an Ogg page of audio holds: it has 255 lacing values, and each takes one. */
private const val PAGE_PACKETS = 255

private const val FLAC_24_BIT = "/flac-big.oga"

private const val TAG = "ConversionDeviceTest"
