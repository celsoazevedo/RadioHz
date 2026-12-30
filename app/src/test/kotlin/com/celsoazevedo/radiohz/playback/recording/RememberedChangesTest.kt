package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.MimeTypes
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.RecordingIndex
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.playback.FIRST_WAIT_MS
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, conversion, stations that change their format: a station heard to change its
 * format is remembered for 90 days after the last change heard, written at most once a day, and a
 * clock set back keeps none for ever. What is remembered can be forgotten at once, for Delete
 * history. The recorder's clock stands at [SampleData.NOW].
 */
@RunWith(AndroidJUnit4::class)
class RememberedChangesTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val settings = MutableStateFlow(Settings())
    private val real =
        RealRecorder(
            flushEveryMs = 10,
            settings = settings,
            codecs =
                Codecs(
                    setOf(MimeTypes.AUDIO_AAC),
                    ConvertedFormat.entries.associateWith { "c2.android.${it.name}.encoder" },
                ),
        )
    private lateinit var index: WatchedIndex
    private var rig: PlayerRig<MediaStoreRecorder>? = null

    /** 44.1 kHz stereo, then 48 kHz mono, in one answer. */
    private val stereo = fixture("lc.aac")
    private val changing = fixture("aac-change.aac")

    @After
    fun tearDown() {
        rig?.close()
        real.close()
    }

    /** The rig, whose recordings index holds [learned] as the recorder is built. */
    private fun rig(vararg learned: StationConversion): PlayerRig<MediaStoreRecorder> =
        PlayerRig { context, clock, index, send, scope ->
            index.stationConversions.value = learned.associateBy { it.stationId }
            this.index = WatchedIndex(index)
            real.make(context, clock, this.index, send, scope)
        }
        .also {
            rig = it
            runBlocking { it.recorder.convertedFormats() }
        }

    /**
     * While set, the read and each save of what is learned wait for it, as on a slow disk, and are
     * counted in [waiting].
     */
    @Volatile private var held: CompletableDeferred<Unit>? = null
    private val waiting = AtomicInteger()

    /** The index, with every record of a station's recordings written to it, in order. */
    private inner class WatchedIndex(private val index: RecordingIndex) : RecordingIndex by index {
        val saved = CopyOnWriteArrayList<StationConversion>()

        override suspend fun conversions(): List<StationConversion> =
            index.conversions().also { pass() }

        override suspend fun saveConversion(conversion: StationConversion) {
            pass()
            index.saveConversion(conversion)
            saved += conversion
        }

        private suspend fun pass() {
            val gate = held ?: return
            waiting.incrementAndGet()
            gate.await()
        }
    }

    /** Lets go what is [held]. */
    private fun letGo() {
        val gate = checkNotNull(held)
        held = null
        gate.complete(Unit)
    }

    /**
     * Converted from the start until 90 days after the last change; from then on a copy is tried
     * again, as it is where the change is at a time ahead of the clock.
     */
    @Test
    fun recordingsAreConvertedFromTheStartForNinetyDays() {
        val times =
            mapOf(
                NOW.minus(NINETY_DAYS).plusMillis(1) to RecordingFormat.Opus,
                NOW.minus(NINETY_DAYS) to RecordingFormat.Aac,
                NOW.minus(NINETY_DAYS).minusMillis(1) to RecordingFormat.Aac,
                NOW.plusMillis(1) to RecordingFormat.Aac,
            )
        val rig = rig(*times.keys.map { told(it).copy(stationId = "$it") }.toTypedArray())

        for ((changedAt, format) in times) {
            rig.server.answer("/$changedAt", audio(stereo))
            rig.play(rig.station("/$changedAt", id = "$changedAt", name = "$changedAt"))
            val recording = rig.startRecording()

            assertEquals("$changedAt", format, recording.format)
            rig.stopRecording(recording.id)
        }
        assertEquals(emptyList<StationConversion>(), index.saved)
    }

    /** A copy tried again that hears a change starts the 90 days again, with the counts kept. */
    @Test
    fun aChangeHeardInACopyTriedAgainIsRemembered() {
        assertChangeHeard(NOW.minus(NINETY_DAYS), RecordingFormat.Aac, remembered = NOW)
    }

    /** So does one after the clock was set back, which would otherwise never be. */
    @Test
    fun aChangeHeardAfterTheClockWasSetBackIsRemembered() {
        assertChangeHeard(NOW.plus(NINETY_DAYS), RecordingFormat.Aac, remembered = NOW)
    }

    /** A change heard in a conversion starts the 90 days again. */
    @Test
    fun aChangeHeardInAConversionStartsTheTimeAgain() {
        assertChangeHeard(NOW.minus(A_DAY), RecordingFormat.Opus, remembered = NOW)
    }

    /** One less than a day after the last kept writes nothing. */
    @Test
    fun aChangeHeardTheSameDayIsNotWritten() {
        val lately = NOW.minus(A_DAY).plusMillis(1)

        assertChangeHeard(lately, RecordingFormat.Opus, remembered = lately)

        assertEquals(emptyList<StationConversion>(), index.saved)
    }

    /** However often the station changes its format in a recording, it is written once. */
    @Test
    fun manyChangesInARecordingAreWrittenOnce() {
        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        val rig = rig()
        rig.server.answer(PATH, audio(changing + changing + changing))
        rig.play(rig.station(PATH))
        val recording = rig.startRecording()

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntil { index.saved.isNotEmpty() }
        rig.runUntilTheWriterWakes(real)

        assertEquals(listOf(StationConversion(STATION, changedAt = NOW)), index.saved)
        rig.stopRecording(recording.id)
    }

    /** Forgotten, here and in the index: the next recording is a copy, and nothing is written. */
    @Test
    fun aStationForgottenIsCopied() {
        val rig = rig(told(NOW))
        rig.server.answer(PATH, audio(stereo))
        rig.play(rig.station(PATH))
        rig.runUntilRecording(RecordingState.Available)

        runBlocking { rig.recorder.forgetConversions() }

        val recording = rig.startRecording()
        assertEquals(RecordingFormat.Aac, recording.format)
        rig.stopRecording(recording.id)
        assertEquals(emptyList<StationConversion>(), index.saved)
        assertEquals(emptyMap<String, StationConversion>(), rig.recordings.stationConversions.value)
    }

    /** Forgotten before the first read has ended, which then brings nothing back. */
    @Test
    fun forgettingBeforeTheFirstReadEndsForgetsAll() {
        held = CompletableDeferred()
        val rig = rig(told(NOW))
        rig.runUntil { waiting.get() == 1 }

        val forgotten = rig.scope.launch { rig.recorder.forgetConversions() }
        letGo()
        rig.runUntil { forgotten.isCompleted }
        rig.server.answer(PATH, audio(stereo))
        rig.play(rig.station(PATH))

        val recording = rig.startRecording()
        assertEquals(RecordingFormat.Aac, recording.format)
        rig.stopRecording(recording.id)
        assertEquals(emptyMap<String, StationConversion>(), rig.recordings.stationConversions.value)
    }

    /**
     * Forgotten while one save is under way and before another of the same station begins: neither
     * brings its record back, and what is learned later of another station is kept.
     */
    @Test
    fun aSaveUnderWayBringsNothingForgottenBack() {
        val rig = rig(StationConversion(STATION, changedAt = NOW))
        rig.server.answer(PATH, audio(stereo))
        rig.play(rig.station(PATH))
        held = CompletableDeferred()
        // Each recording started tells the user, twice at most, and each time is saved.
        val first = rig.startRecording()
        rig.runUntil { waiting.get() == 1 }
        val forgotten = rig.scope.launch { rig.recorder.forgetConversions() }
        rig.stopRecording(first.id)
        rig.play(rig.station(PATH))
        rig.stopRecording(rig.startRecording().id)

        letGo()
        rig.runUntil { forgotten.isCompleted }
        rig.server.answer(OTHER, audio(changing))
        rig.play(rig.station(OTHER, id = OTHER, name = "Other"))
        rig.startRecording()
        rig.runUntil { OTHER in rig.recordings.stationConversions.value }

        assertEquals(setOf(OTHER), rig.recordings.stationConversions.value.keys)
        assertEquals(1, index.saved.count { it.stationId == STATION })
    }

    /** A recording in progress goes on in its file, and a change it hears later is learned anew. */
    @Test
    fun aRecordingInProgressGoesOnWhenItsStationIsForgotten() {
        val rig = rig(told(NOW))
        rig.server.answer(PATH) { request -> audio(if (request == 1) stereo else changing) }
        rig.play(rig.station(PATH))
        val recording = rig.startRecording()
        assertEquals(RecordingFormat.Opus, recording.format)
        rig.runUntilStopped(PATH, requests = 1)

        runBlocking { rig.recorder.forgetConversions() }

        assertEquals(emptyMap<String, StationConversion>(), rig.recordings.stationConversions.value)
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { rig.recordings.stationConversions.value.isNotEmpty() }
        assertEquals(
            listOf(StationConversion(STATION, changedAt = NOW)),
            rig.recordings.stationConversions.value.values.toList(),
        )
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertEquals(listOf(recording.id), rig.recordings.current.map { it.id })
        rig.stopRecording(recording.id)
    }

    /**
     * Records a stream that changes its format of a station last heard to change it at [changedAt]:
     * its first file is in [format], and the time kept becomes [remembered].
     */
    private fun assertChangeHeard(
        changedAt: Instant,
        format: RecordingFormat,
        remembered: Instant,
    ) {
        val rig = rig(told(changedAt))
        rig.server.answer(PATH, audio(changing))
        rig.play(rig.station(PATH))
        assertEquals(format, rig.startRecording().format)

        rig.runUntilStopped(PATH, requests = 1)
        rig.runUntilTheWriterWakes(real)
        rig.runUntil { rig.recordings.stationConversions.value[STATION]?.changedAt == remembered }

        assertEquals(told(remembered), rig.recordings.stationConversions.value[STATION])
        rig.stopRecording(rig.recordings.current.first { it.inProgress }.id)
    }

    /** A station heard to change its format at [changedAt], which the user was told twice. */
    private fun told(changedAt: Instant) =
        StationConversion(STATION, changedAt = changedAt, changeMessages = 2)

    private companion object {
        const val PATH = "/live"
        const val OTHER = "/other"
        val STATION = SampleData.harbourJazz.id
        val NOW: Instant = SampleData.NOW
        val NINETY_DAYS: Duration = Duration.ofDays(90)
        val A_DAY: Duration = Duration.ofDays(1)
    }
}
