package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.extractor.MpegAudioUtil
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.RoomRecordingIndex
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.StationLoadControl
import com.celsoazevedo.radiohz.playback.StreamAddress
import com.celsoazevedo.radiohz.playback.StreamConnections
import com.celsoazevedo.radiohz.playback.buildExoPlayer
import com.celsoazevedo.radiohz.playback.cast.PhoneCastRelay
import com.celsoazevedo.radiohz.playback.mediaItem
import java.io.FileOutputStream
import java.net.InetAddress
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, recording, on Android 10 and 16: the recorder, in the player as it is built,
 * records a local stream of each kind to the real media store, and Android's own decoder
 * (MediaExtractor and MediaCodec) plays every file to the exact duration the frame count gave. Then
 * a file deleted from outside during recording, and recovery of a file left pending with part of a
 * frame at its end. The app's own player plays each file and seeks in it. Every recording made is
 * deleted afterwards.
 */
@RunWith(AndroidJUnit4::class)
class RecorderDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val index = RoomRecordingIndex(database)
    private val files = MediaStoreFiles(context)
    private val messages = CopyOnWriteArrayList<PlayerMessage>()
    private val server = FixtureServer(times = 3)
    private val station = deviceStation()
    private val scope = recorderScope()
    private val recorder =
        MediaStoreRecorder(context, PhoneRecordingPlaces(context), index, { messages += it }, scope)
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

    @Test fun mpeg1Mp3() = recordAndDecode("/mp3-44k.mp3", RecordingFormat.Mp3, samples = 1152)

    @Test fun mpeg2Mp3() = recordAndDecode("/mp3-22k.mp3", RecordingFormat.Mp3, samples = 576)

    @Test fun aacLc() = recordAndDecode("/lc.aac", RecordingFormat.Aac)

    /** Formats: Android's decoder finds the HE-AAC parts behind the AAC-LC core's header. */
    @Test fun heAacV1() = recordAndDecode("/he.aac", RecordingFormat.Aac)

    @Test fun heAacV2() = recordAndDecode("/hev2.aac", RecordingFormat.Aac)

    @Test fun hlsInMpegTs() = recordAndDecode("/hls-ts/index.m3u8", RecordingFormat.Aac, hls = true)

    @Test
    fun hlsPackedAudio() =
        recordAndDecode("/hls-packed/index.m3u8", RecordingFormat.Aac, hls = true)

    /** Formats: Opus in Ogg, saved packet for packet; Android's decoder takes the pre-skip off. */
    @Test fun oggOpus() = recordAndDecode("/opus.ogg", RecordingFormat.Opus, samples = null)

    @Test
    fun hlsOpusInFragmentedMp4() =
        recordAndDecode("/hls-opus-fmp4/index.m3u8", RecordingFormat.Opus, samples = null)

    @Test fun oggVorbis() = recordAndDecode("/vorbis.ogg", RecordingFormat.Vorbis, samples = null)

    /** Formats: FLAC, native, from Ogg and from MP4, saved as native FLAC renumbered from 0. */
    @Test fun nativeFlac() = recordAndDecode("/flac.flac", RecordingFormat.Flac, samples = null)

    @Test fun flacInOgg() = recordAndDecode("/flac.oga", RecordingFormat.Flac, samples = null)

    @Test
    fun hlsFlacInFragmentedMp4() =
        recordAndDecode("/hls-flac-fmp4/index.m3u8", RecordingFormat.Flac, samples = null)

    /** Explicit SBR in MP4: the header names the core rate, and Android plays the HE-AAC. */
    @Test
    fun hlsHeAacWithExplicitSbr() =
        recordAndDecode("/hls-he-fmp4/master.m3u8", RecordingFormat.Aac, hls = true)

    @Test
    fun hlsHeAacV2WithExplicitPs() =
        recordAndDecode("/hls-hev2-fmp4/master.m3u8", RecordingFormat.Aac, hls = true)

    /**
     * Pause, reconnects and format changes: AAC whose rate and channels change within one
     * connection, 44.1 kHz stereo to 48 kHz mono and back, three times over in one answer. The
     * player's decoder is set up again for each format, and the sound goes out at each one's rate
     * and channels. The copy ends at the first change, and the recording goes on converted to Opus,
     * the default, in one file through every later change, with a message; the station is
     * remembered. Android's decoder plays each file at its own format, the copy to its stored
     * duration, the conversion, which follows its first frame's mono, to about its own.
     */
    @OptIn(UnstableApi::class)
    @Test
    fun anAacFormatChangeWithinAConnectionGoesOnConverted() {
        val outputs = CopyOnWriteArrayList<Pair<Int, Int>>()
        onMain {
            exo.addAnalyticsListener(
                object : AnalyticsListener {
                    override fun onAudioTrackInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        config: AudioSink.AudioTrackConfig,
                    ) {
                        outputs += config.sampleRate to Integer.bitCount(config.channelConfig)
                    }
                },
            )
        }
        startRecording("/aac-change.aac", hls = false)
        waitFor(timeoutMs = 60_000) { onMain { exo.playbackState } == Player.STATE_ENDED }
        Log.i(TAG, "Audio outputs: $outputs")
        onMain { recorder.stop() }
        waitFor { rows().size == 2 && rows().none { it.inProgress } }

        assertEquals(setOf(44_100 to 2, 48_000 to 1), outputs.toSet())
        assertEquals(listOf(PlayerMessage.FormatChangesConverted), messages.toList())
        assertEquals(
            listOf(StationConversion(station.id, changesFormat = true, changeMessages = 1)),
            runBlocking { index.conversions() },
        )
        val (copied, converted) = rows().sortedBy { it.id }
        Log.i(TAG, "Files: ${fileName(copied.id)}, ${fileName(converted.id)}")
        assertEquals(RecordingFormat.Aac to null, copied.format to copied.convertedFrom)
        assertEquals(
            RecordingFormat.Opus to SourceFormat.Aac,
            converted.format to converted.convertedFrom,
        )
        val copy = decode(context, copied.uri.toUri())
        assertEquals(44_100 to 2, copy.sampleRate to copy.channels)
        assertDecodesToTheStoredDuration(copied, samples = 1024)
        val conversion = decode(context, converted.uri.toUri())
        Log.i(TAG, "Converted: stored ${converted.duration}, decoded ${conversion.durationUs} us")
        assertEquals(48_000 to 1, conversion.sampleRate to conversion.channels)
        // Opus takes its pre-skip off; its last packet is padded.
        val storedUs = converted.duration.inWholeMicroseconds
        assertTrue(
            "Decoded ${conversion.durationUs} us, stored $storedUs us",
            conversion.durationUs in storedUs - 20_000..storedUs + 4 * 20_000,
        )
        assertTrue("Over a second: $storedUs us", storedUs > 1_000_000)
    }

    /**
     * Capture: with Android's own decoder playing, the file starts with the frame playing at Record
     * and ends with the frame playing at Stop, though the player reads ahead of the sound. MP3 at
     * 44.1 kHz: frame n starts at n times 1,152 samples. The player's own position is the one its
     * playback loop last worked out, up to a quarter of a second behind the sound while decoding,
     * so each end of the file is the frame at that position or one up to 0.3 seconds later.
     */
    @Test
    fun theFileHoldsWhatWasHeardFromRecordToStop() {
        onMain {
            exo.setMediaItem(
                StreamAddress(server.url("/mp3-44k.mp3").toHttpUrl(), false).mediaItem(),
            )
            exo.prepare()
            exo.play()
        }
        waitFor { onMain { exo.currentPosition } >= 1_500 }
        val atRecord = onMain { (exo.currentPosition * 1000).also { recorder.start(station) } }
        waitFor { onMain { exo.currentPosition } >= 3_500 }
        val atStop = onMain { (exo.currentPosition * 1000).also { recorder.stop() } }
        waitFor { rows().isNotEmpty() && rows().none { it.inProgress } }

        val source = asset("mp3-44k.mp3")
        val frames = mp3Frames(ByteArray(source.size * 3) { source[it % source.size] })
        val file =
            checkNotNull(context.contentResolver.openInputStream(rows().single().uri.toUri())).use {
                it.readBytes()
            }
        fun frameAt(positionUs: Long) = (positionUs * 44_100 / 1_000_000 / 1152).toInt()
        val count = mp3Frames(file).size
        val first =
            (frameAt(atRecord)..frameAt(atRecord + LATER_US)).firstOrNull { first ->
                frames
                    .subList(first, first + count)
                    .fold(ByteArray(0)) { all, frame ->
                        all + frame
                    }
                    .contentEquals(file)
            }
        assertTrue("Starts at the frame playing at Record: frame $first", first != null)
        val last = checkNotNull(first) + count - 1
        assertTrue(
            "Ends at the frame playing at Stop: frame $last",
            last in frameAt(atStop)..frameAt(atStop + LATER_US),
        )
    }

    /**
     * Recovery and missing files: a file deleted from outside during recording takes the writes
     * silently; at the end the recording is lost, its row is removed and the screens are told.
     */
    @Test
    fun aFileDeletedFromOutsideDuringRecordingIsLost() {
        val row = startRecording("/lc.aac", hls = false)
        waitFor { recorder.progress.value.bytes > 0 }
        @Suppress("DEPRECATION")
        val path =
            checkNotNull(mediaStoreColumn(context, row.uri.toUri(), MediaStore.MediaColumns.DATA))

        shell("rm $path")
        waitFor { onMain { exo.playbackState } == Player.STATE_ENDED }
        onMain { recorder.stop() }

        waitFor { PlayerMessage.RecordingLost in messages }
        waitFor { rows().isEmpty() }
        assertFalse(files.exists(row.uri))
    }

    /**
     * Recovery: a file left pending with part of a frame at its end, as a crash leaves it, is
     * trimmed to its last whole frame and published, and Android plays it to the stored duration.
     */
    @Test
    fun aFileLeftPendingIsTrimmedAndPublished() {
        val tone = asset("lc.aac")
        val created = checkNotNull(files.create("radiohz-test-left.aac", "audio/aac"))
        checkNotNull(files.open(created.uri)).use {
            FileOutputStream(it.fileDescriptor).write(tone, 0, tone.size - 5)
        }
        val id = runBlocking {
            index.add(
                station.id,
                Instant.now(),
                RecordingFormat.Aac,
                RecordingPlace.Phone,
                PHONE_VOLUME,
                created.uri,
                created.name,
            )
        }

        // The recorder's scope outlives the recovery: it also gives up folders no longer needed.
        runBlocking {
            MediaStoreRecorder(
                    context,
                    PhoneRecordingPlaces(context),
                    index,
                    { messages += it },
                    scope,
                )
                .recover()
                .join()
        }

        val recovered = rows().single { it.id == id }
        assertFalse(recovered.inProgress)
        assertEquals(
            "0",
            mediaStoreColumn(context, created.uri.toUri(), MediaStore.Audio.Media.IS_PENDING),
        )
        assertEquals("radiohz-test-left.aac", fileName(id))
        assertDecodesToTheStoredDuration(recovered, samples = 1024)
        assertTrue(recovered.sizeBytes < tone.size - 5)
    }

    /**
     * Plays [path] from the local server, records it from the moment its format is known to the end
     * of the stream, and decodes the file with Android's decoder.
     */
    private fun recordAndDecode(
        path: String,
        format: RecordingFormat,
        hls: Boolean = path.endsWith(".m3u8"),
        samples: Int? = 1024,
    ) {
        val inProgress = startRecording(path, hls)
        assertEquals(
            "1",
            mediaStoreColumn(context, inProgress.uri.toUri(), MediaStore.Audio.Media.IS_PENDING),
        )
        waitFor(timeoutMs = 60_000) { onMain { exo.playbackState } == Player.STATE_ENDED }
        onMain { recorder.stop() }
        waitFor { rows().none { it.inProgress } }

        val recording = rows().single()
        assertEquals(format, recording.format)
        val name = checkNotNull(fileName(recording.id))
        assertEquals(
            name,
            mediaStoreColumn(context, recording.uri.toUri(), MediaStore.Audio.Media.DISPLAY_NAME),
        )
        assertTrue(name, name.endsWith("." + extensionOf(format)))
        assertEquals(
            "0",
            mediaStoreColumn(context, recording.uri.toUri(), MediaStore.Audio.Media.IS_PENDING),
        )
        assertDecodesToTheStoredDuration(recording, samples)
        assertTrue(messages.isEmpty())
        assertPlaysAndSeeks(recording)
    }

    /**
     * Playing a recording: the app's own player plays [recording] from its media store address, can
     * seek in it, and plays on from halfway through after a seek there.
     */
    private fun assertPlaysAndSeeks(recording: Recording) {
        onMain {
            exo.setMediaItem(MediaItem.fromUri(recording.uri))
            exo.prepare()
        }
        waitFor { onMain { exo.playbackState } == Player.STATE_READY }
        val halfway = recording.duration.inWholeMilliseconds / 2
        val (seekable, duration) = onMain { exo.isCurrentMediaItemSeekable to exo.duration }
        Log.i(TAG, "${recording.format}: seekable $seekable, duration $duration ms")
        assertTrue("Seekable", seekable)
        onMain {
            exo.seekTo(halfway)
            exo.play()
        }
        waitFor { onMain { exo.isPlaying && exo.currentPosition >= halfway } }
        val position = onMain { exo.currentPosition }
        Log.i(TAG, "${recording.format}: playing at $position ms after a seek to $halfway ms")
        onMain { exo.stop() }
    }

    private fun startRecording(path: String, hls: Boolean): Recording {
        onMain {
            exo.setMediaItem(StreamAddress(server.url(path).toHttpUrl(), hls).mediaItem())
            exo.prepare()
            exo.play()
        }
        waitFor { recorder.state.value == RecordingState.Available }
        onMain { recorder.start(station) }
        waitFor { rows().any { it.inProgress } }
        return rows().single()
    }

    /**
     * Android's decoder reads every frame of [recording] and its sound lasts exactly the stored
     * duration, which the frame count gave: frames times [samples] over the core rate.
     */
    private fun assertDecodesToTheStoredDuration(recording: Recording, samples: Int?) {
        val bytes =
            checkNotNull(context.contentResolver.openInputStream(recording.uri.toUri())).use {
                it.readBytes()
            }
        assertEquals(bytes.size.toLong(), recording.sizeBytes)
        val decoded = decode(context, recording.uri.toUri())
        assertTrue(decoded.frames > 0)
        assertEquals(
            "Decoded at ${decoded.sampleRate} Hz, ${decoded.channels} channels",
            recording.duration.inWholeMilliseconds,
            decoded.durationUs / 1000,
        )
        if (samples == null) return
        assertEquals(
            "${decoded.frames} frames at ${decoded.frameRate} Hz",
            decoded.frames * samples * 1_000_000L / decoded.frameRate / 1000,
            recording.duration.inWholeMilliseconds,
        )
    }

    private fun rows(): List<Recording> = runBlocking { index.recordings.first() }

    /** [stream] split into its MPEG audio frames, by the length each frame's header gives. */
    @OptIn(UnstableApi::class)
    private fun mp3Frames(stream: ByteArray): List<ByteArray> {
        val frames = mutableListOf<ByteArray>()
        var at = 0
        while (at + 4 <= stream.size) {
            val header =
                (0 until 4).fold(0) { all, i -> (all shl 8) or (stream[at + i].toInt() and 0xff) }
            val size = MpegAudioUtil.getFrameSize(header)
            check(size > 0) { "No MPEG audio frame at byte $at" }
            frames += stream.copyOfRange(at, at + size)
            at += size
        }
        return frames
    }

    private fun fileName(id: Long): String? =
        database.query("SELECT file_name FROM recordings WHERE id = ?", arrayOf(id)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }
}

/** A station for the emulator tests, stored with its row so that recordings can refer to it. */
internal fun deviceStation() =
    Station(
        id = "0a1b2c3d-0000-4000-8000-0000000000e1",
        name = "Radio Test",
        url = "",
        urlResolved = "",
        homepage = "",
        favicon = "",
        tags = "",
        countryCode = "",
        state = "",
        codec = "",
        bitrate = 0,
        hls = false,
    )

/** How far behind the sound the player's position may be while decoding, and some to spare. */
private const val LATER_US = 300_000L

private const val TAG = "RecorderDeviceTest"
