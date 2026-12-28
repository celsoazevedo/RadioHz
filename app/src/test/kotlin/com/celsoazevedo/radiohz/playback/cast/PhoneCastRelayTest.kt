package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.AacUtil
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.recording.AdtsConfig
import com.celsoazevedo.radiohz.playback.recording.AdtsWriter
import com.celsoazevedo.radiohz.playback.recording.Codecs
import com.celsoazevedo.radiohz.playback.recording.Conversion
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import com.celsoazevedo.radiohz.playback.recording.RealRecorder
import com.celsoazevedo.radiohz.playback.recording.Recorder
import com.celsoazevedo.radiohz.playback.recording.StreamWriter
import com.celsoazevedo.radiohz.playback.recording.adtsFrames
import com.celsoazevedo.radiohz.playback.recording.recorded
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What of the station's frames reaches the device through the relay, and how it starts and stops.
 * The conversion is stood in for by a writer that puts each frame, as it is, behind an ADTS header,
 * so that each can be told from the others; real codecs run in `CastRelayDeviceTest`.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PhoneCastRelayTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    @get:Rule
    val shadowCodecs: ShadowMediaCodecConfig =
        ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val mp3 = format(MimeTypes.AUDIO_MPEG)
    private val vorbis = format(MimeTypes.AUDIO_VORBIS)

    /** The formats a writer was made for. */
    private val writers = CopyOnWriteArrayList<Format>()
    private var writerFor: (Format, Conversion) -> StreamWriter = { format, conversion ->
        if (conversion is Conversion.Encoded) assertEquals("aac-encoder", conversion.encoderName)
        writers += format
        AdtsWriter(AdtsConfig(objectType = 2, samplingIndex = 4, channelConfig = 2))
    }
    /** What each writer was to convert to. */
    private val conversions = CopyOnWriteArrayList<Conversion>()
    private var codecs = { Codecs(emptySet(), mapOf(ConvertedFormat.Aac to "aac-encoder")) }
    private val relay =
        PhoneCastRelay(
            { PhoneAddress("lo", it, 8) },
            { format, conversion ->
                conversions += conversion
                writerFor(format, conversion)
            },
            { codecs() },
        )
    private val station
        get() = relay.capture

    private val clients = mutableListOf<RelayClient>()

    /** A connection to the station. */
    private val period = Any()

    @After
    fun tearDown() {
        relay.stop()
        clients.forEach { it.close() }
        assertNoRelayThreadsLeft()
    }

    /** The picture lives and ends with the stream it goes with. */
    @Test
    fun aPictureIsServedOnlyWhileTheRelayRuns() {
        assertNull(relay.picture(byteArrayOf(1)))
        start()
        val url = checkNotNull(relay.picture(byteArrayOf(1)))
        assertEquals("HTTP/1.1 200 OK", RelayClient(url).also { clients += it }.ask()[0])
        relay.stop()
        assertThrows(IOException::class.java) { RelayClient(url).also { clients += it } }
        assertNull(relay.picture(byteArrayOf(1)))
    }

    private fun start(
        format: CastFormat = CastFormat.Aac,
        refused: Set<RelayOutput> = emptySet(),
        pcm: PcmForm = PcmForm.Wav,
        anew: Boolean = false,
    ): String? = runBlocking {
        relay.start(LOOPBACK, CastSound(format, aacKbps = 160, opusKbps = 96), refused, pcm, anew)
    }

    private fun device(url: String?): RelayClient =
        RelayClient(checkNotNull(url)).also {
            clients += it
            it.ask()
        }

    /** Reads frames from [numbers] of [period], one every 20 ms of its time from [fromMs]. */
    private fun read(numbers: IntRange, fromMs: Long, period: Any = this.period) =
        numbers.forEachIndexed { i, number ->
            frame(number(number), fromMs + 20 * i, period)
        }

    private fun frame(bytes: ByteArray, timeMs: Long, period: Any = this.period) {
        // As in the player's own buffer: something before the frame, and room after it.
        val buffer = ByteBuffer.allocate(bytes.size + 5).put(byteArrayOf(9, 9)).put(bytes)
        station.frame(period, timeMs * 1000, buffer, 2, 2 + bytes.size)
        assertEquals(2 + bytes.size, buffer.position())
    }

    private fun connect(period: Any = this.period, format: Format = mp3) {
        station.periodCreated(period)
        station.format(period, format)
    }

    private fun RelayClient.numbers(count: Int) = List(count) { numbers(frame()).single() }

    @Test
    fun theDeviceGetsEveryFrameReadSinceTheStart() {
        connect()
        read(1..50, fromMs = 0)
        val url = start()
        read(51..250, fromMs = 1_000)

        val device = device(url)
        assertEquals((51..250).toList(), device.numbers(200))
        read(251..260, fromMs = 5_000)
        assertEquals((251..260).toList(), device.numbers(10))
        assertEquals(listOf(mp3), writers.toList())
    }

    /** After a reset Media3 reads again what it had read ahead, here three seconds of it. */
    @Test
    fun framesReadAgainAfterAResetAreLeftOut() {
        connect()
        val device = device(start())
        read(1..200, fromMs = 0)

        station.reset(period, 1_000_000)
        station.format(period, mp3)
        read(51..260, fromMs = 1_000)

        assertEquals((1..260).toList(), device.numbers(260))
    }

    /** Two frames of one time are both taken, as Vorbis's first two are; read again, neither. */
    @Test
    fun framesThatShareATimeAreBothTakenOnce() {
        connect()
        val device = device(start())
        frame(number(1), 0)
        frame(number(2), 0)
        station.reset(period, 0)
        frame(number(1), 0)
        frame(number(2), 0)
        read(3..200, fromMs = 20)
        assertEquals((1..200).toList(), device.numbers(200))
    }

    /** The times start again where the station's stream is loaded again from its start. */
    @Test
    fun framesAfterARestartAreAllTaken() {
        connect()
        val device = device(start())
        read(1..200, fromMs = 40_000)
        station.restart(period)
        station.format(period, mp3)
        read(201..300, fromMs = 0)
        assertEquals((1..300).toList(), device.numbers(300))
    }

    /**
     * The player connects to the station again: the same stream goes on, for the same connection of
     * the device's, and nothing more is taken from the connection before.
     */
    @Test
    fun aNewConnectionToTheStationGoesOnInTheSameStream() {
        connect()
        val device = device(start())
        read(1..200, fromMs = 40_000)

        val next = Any()
        connect(next)
        read(1_000..1_010, fromMs = 60_000)
        station.reset(period, 0)
        station.periodReleased(period)
        read(201..300, fromMs = 0, next)

        assertEquals((1..300).toList(), device.numbers(300))
        assertEquals(1, writers.size)
    }

    /**
     * Started anew, as for a saved recording loaded again at another position: what the player
     * still reads of the source before is left out, and the first frame of the next is the first
     * sent.
     */
    @Test
    fun aStreamStartedAnewLeavesOutTheSourceStillOpen() {
        connect()
        read(1..50, fromMs = 40_000)
        val device = device(start(anew = true))
        station.format(period, mp3)
        read(51..60, fromMs = 41_000)
        assertNull("Nothing is known of the next", relay.output.value)

        val next = Any()
        connect(next)
        read(1..200, fromMs = 10_000, next)
        assertEquals((1..200).toList(), device.numbers(200))
    }

    /**
     * Any request for the stream says that the device reaches the phone, and only a GET that it is
     * sent the stream, until the relay stops or starts.
     */
    @Test
    fun theRelayTellsThatTheDeviceAskedForTheStream() {
        connect()
        val url = checkNotNull(start())
        val picture = checkNotNull(relay.picture(byteArrayOf(1)))
        RelayClient(picture).also { clients += it }.ask()
        assertFalse(relay.reached.value)
        assertFalse(relay.fetched.value)
        device(url)
        assertTrue(relay.reached.value)
        assertTrue(relay.fetched.value)

        val again = checkNotNull(start())
        assertFalse(relay.reached.value)
        assertFalse(relay.fetched.value)
        RelayClient(again).also { clients += it }.ask("HEAD")
        assertTrue(relay.reached.value)
        assertFalse(relay.fetched.value)
        relay.stop()
        assertFalse(relay.reached.value)
    }

    @Test
    fun aNewFormatGoesOnInTheSameStream() {
        connect()
        val device = device(start())
        read(1..200, fromMs = 0)
        station.format(period, vorbis)
        read(201..300, fromMs = 4_000)
        assertEquals((1..300).toList(), device.numbers(300))
        assertEquals(listOf(mp3), writers.toList())
    }

    /** A frame the conversion fails on is lost, and the conversion starts again after it. */
    @Test
    fun aFailedConversionStartsAgain() {
        connect()
        val device = device(start())
        read(1..100, fromMs = 0)
        // More than an ADTS frame can hold.
        repeat(MAX_FAILURES - 1) { frame(ByteArray(10_000), 2_000) }
        read(101..200, fromMs = 2_020)
        assertEquals((1..200).toList(), device.numbers(200))
        assertEquals(MAX_FAILURES, writers.size)
    }

    /** A station the phone cannot convert ends the stream, so that the device does not wait on. */
    @Test
    fun aStationThatCannotBeConvertedEndsTheStream() {
        val works = writerFor
        writerFor = { _, _ -> throw IOException("No decoder") }
        connect()
        val url = start()
        val device = device(url)
        read(1..MAX_FAILURES, fromMs = 0)

        assertTrue(device.ended())
        assertNoRelayThreadsLeft()
        assertThrows(ConnectException::class.java) { RelayClient(checkNotNull(url)) }
        assertEquals(RelayEnd.Why.ConversionFailed, relay.ended.value?.why)
        assertEquals(RelayOutput.Safe, relay.ended.value?.sent)

        // The next start tries again.
        writerFor = works
        val again = device(start())
        assertNull(relay.ended.value)
        read(1..200, fromMs = 1_000)
        assertEquals((1..200).toList(), again.numbers(200))
    }

    /**
     * The player reads on, whatever the conversion does: here it is stuck while twice as much is
     * read as may wait for it. The oldest frames are lost, and what follows is in order, up to the
     * newest.
     */
    @Test
    fun thePlayerNeverWaitsForTheConversion() {
        val stuck = CountDownLatch(1)
        val works = writerFor
        writerFor = { format, conversion ->
            stuck.await()
            works(format, conversion)
        }
        connect()
        val device = device(start())
        val size = 8_000
        val count = (2 * MAX_QUEUED_BYTES / size).toInt()
        fun bytes(number: Int) = ByteBuffer.allocate(size).putInt(number).array()
        frame(bytes(0), 0)
        waitUntil("the conversion is stuck") {
            Thread.getAllStackTraces().keys.any {
                it.name == "$RELAY_THREADS-convert" && it.state == Thread.State.WAITING
            }
        }
        for (number in 1..count) frame(bytes(number), 20L * number)
        // All of it was read while the conversion stood still.
        assertTrue(writers.isEmpty())
        stuck.countDown()

        val got = generateSequence { ByteBuffer.wrap(device.frame()).getInt() }
        val sent = mutableListOf<Int>()
        for (number in got) {
            sent += number
            if (number == count) break
        }
        // But for the first, which was being converted.
        val queued = sent.dropWhile { it == 0 }
        assertTrue("${queued.first()}", queued.first() >= count / 2)
        assertEquals(queued.distinct().sorted(), queued)
    }

    @Test
    fun startingAgainEndsTheStreamBeforeAndGivesAnotherAddress() {
        connect()
        val url = start()
        val device = device(url)
        read(1..200, fromMs = 0)
        assertEquals((1..200).toList(), device.numbers(200))

        val again = start()

        assertNotEquals(url, again)
        assertTrue(device.ended())
        assertThrows(ConnectException::class.java) { RelayClient(checkNotNull(url)) }
        // Nothing of the stream before is in the new one.
        read(201..400, fromMs = 4_000)
        assertEquals((201..400).toList(), device(again).numbers(200))
    }

    /** Stop unblocks a device that waits for sound, and nothing of the relay is left. */
    @Test
    fun stoppingEndsAConnectionThatWaits() {
        connect()
        val url = start()
        val device = device(url)
        read(1..10, fromMs = 0)

        relay.stop()

        assertTrue(device.ended())
        assertNoRelayThreadsLeft()
        assertThrows(ConnectException::class.java) { RelayClient(checkNotNull(url)) }
        // Frames read while stopped pass by, and stopping again does nothing.
        read(11..20, fromMs = 200)
        relay.stop()
    }

    /**
     * Finished at the end of a saved recording: the device gets every frame read, the last ones
     * too, though fewer than it would wait for, and then the stream ends; the converter's thread
     * with it.
     */
    @Test
    fun finishingSendsWhatIsLeftAndThenEndsTheStream() {
        connect()
        val device = device(start())
        read(1..30, fromMs = 0)
        relay.finish()
        assertEquals((1..30).toList(), device.numbers(30))
        assertTrue(device.ended())
        waitUntil("the conversion has ended") {
            Thread.getAllStackTraces().keys.none { it.name == "$RELAY_THREADS-convert" }
        }
    }

    /** Stopped before the start is done, as by a quick pause: the start gives no address. */
    @Test
    fun stoppingDuringAStartHolds() {
        val reading = CountDownLatch(1)
        val read = heldCodecs(reading)
        runBlocking {
            val url = async(start = CoroutineStart.UNDISPATCHED) { relay.start(LOOPBACK, AAC) }
            reading.await()
            relay.stop()
            read.countDown()
            assertNull(url.await())
        }
        assertNoRelayThreadsLeft()
    }

    /** A start that is cancelled leaves nothing listening, however far it had come. */
    @Test
    fun aCancelledStartLeavesNothing() {
        val reading = CountDownLatch(1)
        val read = heldCodecs(reading)
        runBlocking {
            val starting =
                launch(start = CoroutineStart.UNDISPATCHED) { relay.start(LOOPBACK, AAC) }
            reading.await()
            starting.cancel()
            read.countDown()
            starting.join()
        }
        assertNoRelayThreadsLeft()
    }

    /** Has a start tell [reading] once it reads the codecs, and wait for the latch returned. */
    private fun heldCodecs(reading: CountDownLatch): CountDownLatch {
        val held = CountDownLatch(1)
        val real = codecs
        codecs = {
            reading.countDown()
            held.await()
            real()
        }
        return held
    }

    /**
     * In the real player, around the recorder's own capture: the device gets every frame of the
     * station, the changes of format within it included, once and in order.
     */
    @Test
    fun theDeviceGetsAllThePlayerReads() {
        val recorder = RealRecorder()
        val rig = PlayerRig { context, clock, index, send, scope ->
            val real = recorder.make(context, clock, index, send, scope)
            object : Recorder by real {
                override fun capture(source: MediaSource) = relay.capture(real.capture(source))
            }
        }
        try {
            // 8 seconds, sent at once: a connection begins with the newest 10 at most.
            val stream = repeated(fixture("aac-change.aac"), 2)
            rig.server.answer("/live.aac", audio(stream))
            val device = device(start())

            rig.player.playStation(rig.station("/live.aac").id)
            rig.runUntil { rig.recorder.state.value == RecordingState.Available }
            rig.runUntilStopped()

            val sent = adtsFrames(stream).map { it.payload.toList() }
            assertEquals(sent, List(sent.size) { device.frame().toList() })
        } finally {
            rig.close()
            recorder.close()
        }
    }

    @Test
    fun withoutAnEncoderOrAnAddressThereIsNoStream() {
        val works = codecs
        codecs = { Codecs(emptySet(), mapOf(ConvertedFormat.Opus to "opus-encoder")) }
        assertNull(start())
        val nowhere =
            PhoneCastRelay({ null }, { format, conversion -> writerFor(format, conversion) }, works)
        assertNull(runBlocking { nowhere.start(LOOPBACK, AAC) })
        assertNoRelayThreadsLeft()
    }

    /** AAC allows 6 bits a sample of each channel at most. */
    @Test
    fun aacsBitrateIsTheOneChosenOrTheHighestItAllows() {
        assertEquals(256, aacBitrateKbps(256, 48_000, 2))
        assertEquals(192, aacBitrateKbps(192, 44_100, 1))
        assertEquals(192, aacBitrateKbps(256, 16_000, 6))
        assertEquals(132, aacBitrateKbps(192, 22_050, 1))
        assertEquals(48, aacBitrateKbps(192, 8_000, 1))
        assertEquals(192, aacBitrateKbps(192, Format.NO_VALUE, Format.NO_VALUE))
    }

    // What is sent

    /** Automatic sends the station as it is, frame for frame, with nothing converted. */
    @Test
    fun automaticSendsTheStationsOwnAudio() {
        val stream = fixture("lc.aac")
        val frames = adtsFrames(stream)
        connect(format = aac(44_100))
        val url = start(CastFormat.Automatic)
        repeat(200) { frame(frames[it % frames.size].payload, 23L * it) }
        assertEquals(
            RelayOutput.Encoded(RecordingFormat.Aac, converted = false),
            relay.output.value,
        )
        val device = device(url)
        repeat(200) {
            assertEquals(frames[it % frames.size].payload.toList(), device.frame().toList())
        }
        assertTrue(writers.isEmpty())
    }

    /**
     * What is sent as it is cannot change its format on the way: the stream ends, and the next has
     * the new format.
     */
    @Test
    fun aCopyEndsWhereTheStationChangesItsFormat() {
        connect(format = aac(44_100))
        val device = device(start(CastFormat.Automatic))
        read(1..200, fromMs = 0)
        assertEquals((1..200).toList(), device.numbers(200))

        // Another connection to the station in the same format goes on.
        val next = Any()
        connect(next, aac(44_100))
        read(201..210, fromMs = 0, next)
        assertEquals((201..210).toList(), device.numbers(10))

        station.format(next, aac(48_000))
        assertNull(relay.ended.value)
        read(211..211, fromMs = 1_000, next)
        assertTrue(device.ended())
        assertNoRelayThreadsLeft()
        assertEquals(RelayEnd.Why.FormatChanged, relay.ended.value?.why)
        relay.stop()
        assertNull("An end asked for is not its own", relay.ended.value)
    }

    /** Each format with a bitrate is converted at its own; FLAC has none. */
    @Test
    fun theConversionIsTheOneChosen() {
        codecs = { Codecs(emptySet(), ConvertedFormat.entries.associateWith { "aac-encoder" }) }
        connect()
        for ((chosen, converted) in
            listOf(
                CastFormat.Aac to (ConvertedFormat.Aac to 160),
                CastFormat.Opus to (ConvertedFormat.Opus to 96),
                CastFormat.Flac to (ConvertedFormat.Flac to 0),
            )) {
            conversions.clear()
            start(chosen)
            frame(number(1), 0)
            assertEquals(
                RelayOutput.Encoded(converted.first.recorded, converted = true),
                relay.output.value,
            )
            waitUntil("a writer for $chosen") { conversions.isNotEmpty() }
            val (target, kbps) = converted
            assertEquals(listOf(Conversion.Encoded(target, "aac-encoder", kbps)), conversions)
        }
    }

    /**
     * A relay started before the next station's connection is open takes nothing from the format of
     * the one before: what it sends is chosen from the next one's, and the stream goes on.
     */
    @Test
    fun theFormatOfTheConnectionBeforeIsNotTaken() {
        codecs = { Codecs(emptySet(), ConvertedFormat.entries.associateWith { "aac-encoder" }) }
        connect()
        start(CastFormat.Automatic)
        val next = Any()
        connect(next, aac(44_100))
        val frames = adtsFrames(fixture("lc.aac"))
        repeat(10) { frame(frames[it].payload, 23L * it, next) }
        assertEquals(
            RelayOutput.Encoded(RecordingFormat.Aac, converted = false),
            relay.output.value,
        )
    }

    /**
     * What is sent is known as soon as the player reads the station's format, before any of its
     * sound, so that the device can be given the stream while the phone buffers; and no longer once
     * the stream ends.
     */
    @Test
    fun whatIsSentIsKnownOnceTheFormatIsRead() {
        station.periodCreated(period)
        start()
        assertNull(relay.output.value)
        station.format(period, mp3)
        assertEquals(RelayOutput.Encoded(RecordingFormat.Aac, converted = true), relay.output.value)
        relay.stop()
        assertNull(relay.output.value)
    }

    /** AAC sent in place of the format chosen has AAC's bitrate, never Opus'. */
    @Test
    fun aacInPlaceOfOpusHasAacsBitrate() {
        codecs = { Codecs(emptySet(), ConvertedFormat.entries.associateWith { "aac-encoder" }) }
        connect()
        start(
            CastFormat.Opus,
            refused = setOf(RelayOutput.Encoded(RecordingFormat.Opus, converted = true)),
        )
        frame(number(1), 0)
        assertEquals(RelayOutput.Safe, relay.output.value)
        waitUntil("a writer") { conversions.isNotEmpty() }
        assertEquals(
            listOf(Conversion.Encoded(ConvertedFormat.Aac, "aac-encoder", 160)),
            conversions,
        )
    }

    /** What the device refused, the phone cannot encode or no stream can hold is sent as AAC. */
    @Test
    fun aacIsSentWhereWhatIsAskedForCannotBe() {
        val all = ConvertedFormat.entries.associateWith { "encoder" }
        val copy = RelayOutput.Encoded(RecordingFormat.Mp3, converted = false)
        val opus = RelayOutput.Encoded(RecordingFormat.Opus, converted = true)
        assertEquals(copy, relayOutput(CastFormat.Automatic, mp3, all, emptySet()))
        assertEquals(copy, relayOutput(CastFormat.Automatic, mp3, all, setOf(opus)))
        assertEquals(opus, relayOutput(CastFormat.Opus, mp3, all, setOf(copy)))
        val safe = RelayOutput.Safe
        assertEquals(safe, relayOutput(CastFormat.Automatic, mp3, all, setOf(copy)))
        assertEquals(safe, relayOutput(CastFormat.Opus, mp3, all, setOf(opus)))
        assertEquals(safe, relayOutput(CastFormat.Opus, mp3, emptyMap(), emptySet()))
        assertEquals(
            safe,
            relayOutput(CastFormat.Automatic, format(MimeTypes.AUDIO_AC3), all, emptySet()),
        )
    }

    /** Where the device refused AAC too, it is sent uncompressed, in the form asked for. */
    @Test
    fun uncompressedAudioIsSentWhereAacIsRefusedToo() {
        val all = ConvertedFormat.entries.associateWith { "encoder" }
        val copy = RelayOutput.Encoded(RecordingFormat.Mp3, converted = false)
        val safe = RelayOutput.Safe
        assertEquals(
            RelayOutput.Pcm(PcmForm.Wav, 44_100),
            relayOutput(CastFormat.Automatic, mp3, all, setOf(copy, safe)),
        )
        assertEquals(
            RelayOutput.Pcm(PcmForm.L16, 44_100),
            relayOutput(CastFormat.Aac, mp3, all, setOf(safe), PcmForm.L16),
        )
    }

    /**
     * Uncompressed audio is at 44.1 or 48 kHz, as DLNA has it: 44.1 kHz for the rates that divide
     * it, as HE-AAC's core rate at half of it, and 48 kHz for any other.
     */
    @Test
    fun uncompressedAudioIsAt44Or48Khz() {
        for (rate in listOf(44_100, 22_050, 11_025)) assertEquals(44_100, pcmRate(rate))
        for (rate in listOf(48_000, 32_000, 24_000, 16_000, 8_000, 96_000, 88_200)) {
            assertEquals("$rate", 48_000, pcmRate(rate))
        }
        assertEquals(48_000, pcmRate(Format.NO_VALUE))
    }

    /** The station's audio is converted to uncompressed audio by the recorder's conversion. */
    @Test
    fun uncompressedAudioIsTheConversionsToo() {
        connect(format = aac(22_050))
        start(refused = setOf(RelayOutput.Safe), pcm = PcmForm.L16)
        frame(number(1), 0)
        assertEquals(RelayOutput.Pcm(PcmForm.L16, 44_100), relay.output.value)
        waitUntil("a writer") { conversions.isNotEmpty() }
        assertEquals(listOf(Conversion.Pcm(44_100, PcmForm.L16)), conversions.toList())
    }

    /** AAC-LC in stereo at [rate], as Media3 describes it. */
    private fun aac(rate: Int): Format =
        format(MimeTypes.AUDIO_AAC)
            .buildUpon()
            .setSampleRate(rate)
            .setInitializationData(listOf(AacUtil.buildAacLcAudioSpecificConfig(rate, 2)))
            .build()

    private fun format(mime: String) =
        Format.Builder().setSampleMimeType(mime).setSampleRate(44_100).setChannelCount(2).build()

    private companion object {
        val LOOPBACK: InetAddress = InetAddress.getByName("127.0.0.1")
        val AAC = CastSound(CastFormat.Aac)
    }
}
