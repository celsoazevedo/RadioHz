package com.celsoazevedo.radiohz.playback.recording

import android.media.MediaCodecList
import android.media.MediaCrypto
import android.media.MediaFormat
import android.view.Surface
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.AacUtil
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.damagedAdtsHeaders
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.SampleData
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowMediaCodec

/**
 * docs/playback.md, pause, reconnects and format changes: an AAC stream whose format changes within
 * one connection, as when an advert is spliced in. A copy ends at the first frame of the new
 * format, and the recording goes on converted in one new file, as one recording in progress; the
 * station is remembered, its later recordings are converted from the start, and the user is told
 * twice at most. Where the phone cannot decode the new format, a copy goes on in a new file at each
 * change, without a message, as one recording in progress whose time, size and limit cover every
 * file. A conversion goes on in the same file; damaged headers change nothing. Only the file in
 * progress is spoken of.
 */
@RunWith(AndroidJUnit4::class)
class FormatChangeWithinAConnectionTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val settings = MutableStateFlow(Settings())
    private val encoders = ConvertedFormat.entries.associateWith { "c2.android.${it.name}.encoder" }

    /** A phone that converts AAC. */
    private val phone = Codecs(setOf(MimeTypes.AUDIO_AAC), encoders)

    /** A phone with no AAC decoder to convert with: a copy goes on copied. */
    private val noAacDecoder = Codecs(emptySet(), encoders)

    private var real: RealRecorder? = null
    private var rig: PlayerRig<MediaStoreRecorder>? = null

    /** 44.1 kHz stereo, then 48 kHz mono, in one answer. */
    private val stereo = fixture("lc.aac")
    private val changing = fixture("aac-change.aac")
    private val mono = changing.copyOfRange(stereo.size, changing.size)

    @After
    fun tearDown() {
        rig?.close()
        real?.close()
    }

    /**
     * The rig, on a phone with [codecs], whose recordings index holds [learned] as the recorder is
     * built, as after a restart.
     */
    private fun rig(
        queueBytes: Long = QUEUE_BYTES,
        limitLength: (RecordingLimit) -> Duration? = RecordingLimit::length,
        codecs: Codecs = noAacDecoder,
        learned: List<StationConversion> = emptyList(),
    ) =
        RealRecorder(
                flushEveryMs = 10,
                settings = settings,
                codecs = codecs,
                limitLength = limitLength,
                queueBytes = queueBytes,
            )
            .let { real ->
                this.real = real
                PlayerRig { context, clock, index, send, scope ->
                    index.stationConversions.value = learned.associateBy { it.stationId }
                    real.make(context, clock, index, send, scope)
                }
                    .also { rig = it }
            }

    /**
     * The first change in a copy ends its file and goes on converted, to the converted format
     * chosen, in one new file through every later change; the station is remembered, and the user
     * told.
     */
    @Test
    fun aCopyGoesOnConvertedFromTheFirstChange() {
        val rig = rig(codecs = phone)
        val real = checkNotNull(real)
        runBlocking { rig.recorder.convertedFormats() }
        rig.server.answer(PATH, audio(changing + stereo + changing))
        val station = rig.station(PATH)
        rig.play(station)
        val first = rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntil { rig.recordings.current.size == 2 }
        rig.runUntilTheWriterWakes(real)
        val copied = checkNotNull(rig.finished(first.id))
        val converted = rig.recordings.current.single { it.id != first.id }

        assertArrayEquals(stereo, real.files.bytes(copied.uri))
        assertEquals(null, copied.convertedFrom)
        assertEquals(RecordingFormat.Opus, converted.format)
        assertEquals(SourceFormat.Aac, converted.convertedFrom)
        assertTrue(converted.fileName.endsWith(".opus"))
        // Every later change goes on in the same file.
        assertEquals(2, rig.recordings.current.size)
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertEquals(setOf(PlayerMessage.FormatChangesConverted), rig.player.messages.value)
        assertEquals(
            StationConversion(station.id, changedAt = SampleData.NOW, changeMessages = 1),
            rig.recordings.stationConversions.value[station.id],
        )
        rig.stopRecording(converted.id)
    }

    /**
     * A station remembered for its changes is converted from the start of each later recording; the
     * user is told once more, as the next recording starts, and never again.
     */
    @Test
    fun laterRecordingsOfTheStationAreConvertedFromTheStart() {
        val rig = rig(codecs = phone)
        runBlocking { rig.recorder.convertedFormats() }
        rig.server.answer(PATH, audio(changing))
        val station = rig.station(PATH)
        rig.play(station)
        rig.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilMessage(PlayerMessage.FormatChangesConverted)
        rig.player.stopRecording()
        rig.runUntilRecording(RecordingState.Available)
        rig.messageShown(PlayerMessage.FormatChangesConverted)

        val second = rig.recordAgain(station)
        assertEquals(RecordingFormat.Opus, second.format)
        assertEquals(SourceFormat.Aac, second.convertedFrom)
        rig.runUntilMessage(PlayerMessage.FormatChangesConverted)
        rig.stopRecording(second.id)
        rig.messageShown(PlayerMessage.FormatChangesConverted)

        val third = rig.recordAgain(station)
        assertEquals(RecordingFormat.Opus, third.format)
        rig.stopRecording(third.id)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
        assertEquals(
            StationConversion(station.id, changedAt = SampleData.NOW, changeMessages = 2),
            rig.recordings.stationConversions.value[station.id],
        )
    }

    /** What was learned of a station, and how often the user was told, outlives the process. */
    @Test
    fun whatIsLearnedIsKeptAcrossARestart() {
        val id = SampleData.harbourJazz.id
        val rig =
            rig(
                codecs = phone,
                learned =
                    listOf(StationConversion(id, changedAt = SampleData.NOW, changeMessages = 1)),
            )
        runBlocking { rig.recorder.convertedFormats() }
        rig.server.answer(PATH, audio(stereo))
        rig.play(rig.station(PATH))

        val recording = rig.startRecording()

        assertEquals(RecordingFormat.Opus, recording.format)
        rig.runUntilMessage(PlayerMessage.FormatChangesConverted)
        rig.stopRecording(recording.id)
        assertEquals(
            StationConversion(id, changedAt = SampleData.NOW, changeMessages = 2),
            rig.recordings.stationConversions.value[id],
        )
    }

    /** Told twice already, before the restart: never again. */
    @Test
    fun toldTwiceIsNeverToldAgain() {
        val id = SampleData.harbourJazz.id
        val rig =
            rig(
                codecs = phone,
                learned =
                    listOf(StationConversion(id, changedAt = SampleData.NOW, changeMessages = 2)),
            )
        runBlocking { rig.recorder.convertedFormats() }
        rig.server.answer(PATH, audio(stereo))
        rig.play(rig.station(PATH))

        val recording = rig.startRecording()

        assertEquals(RecordingFormat.Opus, recording.format)
        rig.stopRecording(recording.id)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /**
     * With Always convert, the conversion is the user's choice: the station is remembered, and
     * nothing is said.
     */
    @Test
    fun alwaysConvertRemembersTheStationAndSaysNothing() {
        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        val rig = rig(codecs = phone)
        val real = checkNotNull(real)
        runBlocking { rig.recorder.convertedFormats() }
        rig.server.answer(PATH, audio(changing))
        val station = rig.station(PATH)
        rig.play(station)
        val row = rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilTheWriterWakes(real)
        rig.runUntil { rig.recordings.stationConversions.value[station.id] != null }

        assertEquals(listOf(row.id), rig.recordings.current.map { it.id })
        assertEquals(SourceFormat.Aac, row.convertedFrom)
        assertEquals(
            StationConversion(station.id, changedAt = SampleData.NOW),
            rig.recordings.stationConversions.value[station.id],
        )
        rig.stopRecording(row.id)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /**
     * Plays another station, then [recorded] again, which now sends [stereo] alone, and records it:
     * the recording's row.
     */
    private fun PlayerRig<MediaStoreRecorder>.recordAgain(recorded: Station): Recording {
        server.answer(OTHER, audio(stereo))
        play(station(OTHER, id = "other", name = "Other"))
        server.answer(PATH, audio(stereo))
        play(station(PATH))
        check((player.state.value.item as? PlayerItem.LiveStation)?.station?.id == recorded.id)
        return startRecording()
    }

    /** The screens have shown [message], and the player has forgotten it. */
    private fun PlayerRig<MediaStoreRecorder>.messageShown(message: PlayerMessage) {
        player.messageShown(message)
        runUntil { message !in player.messages.value }
    }

    @Test
    fun withoutADecoderACopyGoesOnInANewFileAsOneRecording() {
        val rig = rig()
        val real = checkNotNull(real)
        val states = CopyOnWriteArrayList<RecordingState>()
        rig.server.answer(PATH, audio(changing))
        rig.play(rig.station(PATH))
        rig.scope.launch { rig.player.state.collect { states += it.recording } }
        val first = rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntil { rig.recordings.current.size == 2 }
        val second = rig.recordings.current.first { it.id != first.id }
        val firstSaved = checkNotNull(rig.finished(first.id))
        rig.runUntilTheWriterWakes(real)
        val shown = rig.recorder.progress.value
        val secondSaved = checkNotNull(rig.stopRecording(second.id))

        // Each file holds its own frames, behind headers that say what they are.
        assertArrayEquals(stereo, real.files.bytes(firstSaved.uri))
        assertArrayEquals(mono, real.files.bytes(secondSaved.uri))
        assertEquals(stereo.size + mono.size.toLong(), shown.bytes)
        assertEquals(firstSaved.duration + secondSaved.duration, shown.recorded)
        assertEquals(
            listOf(duration(stereo, 44_100), duration(mono, 48_000)),
            listOf(firstSaved.duration, secondSaved.duration),
        )
        // Both start in the same minute; the second is named as any recording is, numbered.
        assertEquals(
            firstSaved.fileName.replace(".aac", " (1).aac"),
            secondSaved.fileName,
        )
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
        val during = states.dropWhile { it != RecordingState.InProgress }
        assertEquals(
            "Never shown as not recording between the files",
            listOf(RecordingState.InProgress, RecordingState.Available),
            during.distinct(),
        )
        assertEquals(RecordingState.Available, during.last())
    }

    /** Recording limit counts the audio of every file of the recording. */
    @Test
    fun theLimitCoversEveryFile() {
        settings.value = Settings(recordingLimit = RecordingLimit.SixHours)
        val rig =
            rig(limitLength = { if (it == RecordingLimit.SixHours) 3_500.milliseconds else null })
        rig.server.answer(PATH, audio(changing))
        rig.play(rig.station(PATH))
        val first = rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilMessage(PlayerMessage.StoppedAfter6Hours)

        assertEquals(RecordingState.Available, rig.recorder.state.value)
        rig.runUntil { rig.recordings.current.none { it.inProgress } }
        assertEquals(2, rig.recordings.current.size)
        assertTrue(rig.recordings.current.any { it.id == first.id })
    }

    /**
     * A conversion goes on in the same file: the converter's decoder is set up again for the new
     * format. Robolectric's codecs give no sound, so no audio reaches the file before Stop, and it
     * goes, with its row; what matters here is that no second file is made and no message comes.
     */
    @Test
    fun aConversionGoesOnInTheSameFile() {
        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        val configured = watchAacDecoders()
        val rig = rig(codecs = phone)
        val real = checkNotNull(real)
        runBlocking { rig.recorder.convertedFormats() }
        rig.server.answer(PATH, audio(changing))
        rig.play(rig.station(PATH))
        val row = rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilTheWriterWakes(real)

        assertEquals(listOf(row.id), rig.recordings.current.map { it.id })
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
        // The converter's decoders, which alone ask AAC to mix down: one for each format, each
        // with its own AudioSpecificConfig.
        val converters = configured.filter { it.containsKey("aac-max-output-channel_count") }
        assertEquals(
            listOf(
                AacUtil.buildAudioSpecificConfig(2, 4, 2).toList(),
                AacUtil.buildAudioSpecificConfig(2, 3, 1).toList(),
            ),
            converters.map { format ->
                val csd = checkNotNull(format.getByteBuffer("csd-0")).duplicate()
                ByteArray(csd.remaining()).also { csd.get(it) }.toList()
            },
        )
        rig.stopRecording(row.id)
    }

    /** Headers that are damaged, rather than changed, do not start another file. */
    @Test
    fun damagedHeadersDoNotStartAnotherFile() {
        val rig = rig()
        val real = checkNotNull(real)
        rig.server.answer(PATH, audio(damagedAdtsHeaders(repeated(stereo, 2))))
        rig.play(rig.station(PATH))
        val row = rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilTheWriterWakes(real)

        assertEquals(listOf(row.id), rig.recordings.current.map { it.id })
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
        checkNotNull(rig.stopRecording(row.id))
    }

    /** A change and a change back give three files, each with its own frames. */
    @Test
    fun aChangeAndAChangeBackGiveThreeFiles() {
        val rig = rig()
        val real = checkNotNull(real)
        rig.server.answer(PATH, audio(changing + stereo))
        rig.play(rig.station(PATH))
        rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntil { rig.recordings.current.size == 3 }
        rig.player.stopRecording()
        rig.runUntil { rig.recordings.current.none { it.inProgress } }

        val saved = rig.recordings.current.sortedBy { it.id }
        assertEquals(
            listOf(stereo, mono, stereo).map { it.toList() },
            saved.map { real.files.bytes(it.uri).toList() },
        )
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /**
     * Free space falls under 100 MB before the change, and the next file cannot be made: the
     * recording stops for want of space, as at a sync, and the file before is kept.
     */
    @Test
    fun noRoomForTheNextFileSaysLowSpace() {
        val rig = rig()
        val real = checkNotNull(real)
        rig.server.answer(PATH, audio(changing))
        rig.play(rig.station(PATH))
        val first = rig.startRecording()
        real.files.freeSpace = 0

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilMessage(PlayerMessage.LowSpace)

        assertEquals(setOf(PlayerMessage.LowSpace), rig.player.messages.value)
        assertEquals(RecordingState.Available, rig.recorder.state.value)
        val saved = checkNotNull(rig.finished(first.id))
        assertArrayEquals(stereo, real.files.bytes(saved.uri))
        assertEquals(listOf(first.id), rig.recordings.current.map { it.id })
    }

    /**
     * The first file cannot be made, once the change has started the next: nothing is said of it,
     * and the recording goes on in the next file, the first of its files that is made.
     */
    @Test
    fun aFirstFileNotMadeAfterTheChangeSaysNothing() {
        val rig = rig()
        val real = checkNotNull(real)
        val gate = CountDownLatch(1)
        real.files.openGate = gate
        real.files.opensToRefuse.set(1)
        rig.server.answer(PATH, audio(changing))
        rig.play(rig.station(PATH))
        rig.player.startRecording()
        rig.runUntilStopped(PATH, requests = 1)

        real.files.openGate = null
        gate.countDown()
        rig.runUntil { rig.recordings.current.any { it.inProgress } }
        val next = rig.recordings.current.single()
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        val saved = checkNotNull(rig.stopRecording(next.id))

        assertArrayEquals(mono, real.files.bytes(saved.uri))
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /**
     * Stop while the next file waits for the one before: both are made, each with its frames, and
     * published.
     */
    @Test
    fun stopBeforeTheNextFileIsMadeKeepsBoth() {
        val rig = rig()
        val real = checkNotNull(real)
        val gate = CountDownLatch(1)
        real.files.openGate = gate
        rig.server.answer(PATH, audio(changing))
        rig.play(rig.station(PATH))
        rig.player.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        rig.player.stopRecording()
        rig.runUntilRecording(RecordingState.Available)

        real.files.openGate = null
        gate.countDown()
        rig.runUntil {
            rig.recordings.current.size == 2 && rig.recordings.current.none { it.inProgress }
        }

        val saved = rig.recordings.current.sortedBy { it.id }
        assertEquals(
            listOf(stereo, mono).map { it.toList() },
            saved.map { real.files.bytes(it.uri).toList() },
        )
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /**
     * The next file's first frames fill the queue while the file before is still being made: the
     * recording stops with a message, and both files keep what was queued.
     */
    @Test
    fun aFullQueueInTheNextFileStopsTheRecording() {
        val rig = rig(queueBytes = 8_000)
        val real = checkNotNull(real)
        val gate = CountDownLatch(1)
        real.files.openGate = gate
        val start = adtsFrames(stereo).take(10).map { it.bytes }.reduce(ByteArray::plus)
        rig.server.answer(PATH, audio(start + mono + mono))
        rig.play(rig.station(PATH))
        rig.player.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)
        assertEquals(RecordingState.Available, rig.recorder.state.value)

        real.files.openGate = null
        gate.countDown()
        rig.runUntil {
            rig.recordings.current.size == 2 && rig.recordings.current.none { it.inProgress }
        }

        val (first, next) =
            rig.recordings.current.sortedBy { it.id }.map { real.files.bytes(it.uri) }
        // Record takes the frame playing, a few frames in.
        assertTrue(first.isNotEmpty())
        assertArrayEquals(start.copyOfRange(start.size - first.size, start.size), first)
        // The queue holds the frames without their headers.
        val payloads = adtsFrames(next).sumOf { it.payload.size }
        assertTrue("$payloads bytes queued", payloads in 1..8_000)
        assertArrayEquals((mono + mono).copyOf(next.size), next)
        assertEquals(setOf(PlayerMessage.RecordingInterrupted), rig.player.messages.value)
    }

    /**
     * Records the format of each AAC decoder set up from now on, the player's and the converter's,
     * whose shadow drops what it is given, as Media3's does.
     */
    private fun watchAacDecoders(): List<MediaFormat> {
        val configured = CopyOnWriteArrayList<MediaFormat>()
        val name =
            MediaCodecList(MediaCodecList.REGULAR_CODECS)
                .findDecoderForFormat(
                    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44_100, 2),
                )
        val codec =
            object : ShadowMediaCodec.CodecConfig.Codec {
                override fun process(input: ByteBuffer, output: ByteBuffer) {
                    input.position(input.limit())
                }

                override fun onConfigured(
                    format: MediaFormat,
                    surface: Surface?,
                    crypto: MediaCrypto?,
                    flags: Int,
                ) {
                    configured += format
                }
            }
        ShadowMediaCodec.addDecoder(
            checkNotNull(name),
            ShadowMediaCodec.CodecConfig(20_000, 20_000, codec),
        )
        return configured
    }

    /** The duration of the ADTS frames in [adts], at [rate]. */
    private fun duration(adts: ByteArray, rate: Int): Duration =
        (adtsFrames(adts).size * 1024L * 1_000_000 / rate).microseconds

    private companion object {
        const val PATH = "/live"
        const val OTHER = "/other"
    }
}
