package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.playback.FIRST_WAIT_MS
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.mp3InChannelMode
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.playback.streamsOf
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, pause, reconnects and format changes, for the formats other than AAC
 * (`FormatChangeWithinAConnectionTest`): one rule for all. Where the format of the stream recorded
 * changes, within a connection or after a reconnect, a copy's file ends whole and the recording
 * goes on, converted, in one new file; copied, where the phone cannot decode the new format; and a
 * conversion goes on in its file. It is one recording in progress throughout.
 */
@RunWith(AndroidJUnit4::class)
class EveryFormatChangeTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val settings = MutableStateFlow(Settings())
    private var real: RealRecorder? = null
    private var rig: PlayerRig<MediaStoreRecorder>? = null

    private val stereo = fixture("mp3-44k.mp3")
    private val mono = fixture("mp3-22k.mp3")

    /** Long enough that a clock counted again at the other rate would be seconds out. */
    private val long = repeated(stereo, 5)

    @After
    fun tearDown() {
        rig?.close()
        real?.close()
    }

    // Each change below goes three ways: copied, copied then converted, and converted.

    @Test fun mp3DownCopied() = assertCopied(long + mono, mp3(long, mono))

    @Test fun mp3DownGoesOnConverted() = assertGoesOnConverted(long + mono, mp3(long))

    @Test fun mp3DownConverted() = assertConverted(long + mono, SourceFormat.Mp3)

    @Test
    fun mp3UpAndBackCopied() =
        assertCopied(
            repeated(mono, 5) + stereo + mono,
            mp3(repeated(mono, 5), stereo, mono),
        )

    @Test
    fun mp3UpAndBackGoesOnConverted() =
        assertGoesOnConverted(repeated(mono, 5) + stereo + mono, mp3(repeated(mono, 5)))

    @Test
    fun mp3UpAndBackConverted() =
        assertConverted(repeated(mono, 5) + stereo + mono, SourceFormat.Mp3)

    @Test fun opusCopied() = assertCopied(OPUS, ogg(OPUS))

    @Test fun opusGoesOnConverted() = assertGoesOnConverted(OPUS, ogg(OPUS))

    @Test fun opusConverted() = assertConverted(OPUS, SourceFormat.Opus)

    @Test fun vorbisCopied() = assertCopied(VORBIS, ogg(VORBIS))

    @Test fun vorbisGoesOnConverted() = assertGoesOnConverted(VORBIS, ogg(VORBIS))

    @Test fun vorbisConverted() = assertConverted(VORBIS, SourceFormat.Vorbis)

    @Test fun flacInOggCopied() = assertCopied(FLAC, ogg(FLAC))

    @Test fun flacInOggGoesOnConverted() = assertGoesOnConverted(FLAC, ogg(FLAC))

    @Test fun flacInOggConverted() = assertConverted(FLAC, SourceFormat.Flac)

    /** Ogg streams of other codecs, one after the other, in one connection. */
    @Test
    fun anotherCodecInOggCopied() {
        val streams = listOf("opus.ogg", "vorbis.ogg", "flac.oga").map(::fixture)
        assertCopied(streams.reduce(ByteArray::plus), streams.map { packets(it) })
    }

    /** Each song in a chain of the same setup goes on in the same file. */
    @Test
    fun aChainOfOneSetupIsOneFile() {
        for (name in listOf("opus-chained.ogg", "vorbis-chained.ogg", "flac-chained.oga")) {
            val (first, second) = streamsOf(fixture(name))
            tearDown()
            assertCopied(first + second, listOf(packets(first) + packets(second)))
        }
    }

    /** MP3 that turns from stereo to mono and back is one stream, copied or converted. */
    @Test
    fun mp3InMonoAndStereoIsOneFile() {
        val stream = stereo + mp3InChannelMode(stereo, mode = MONO) + stereo
        assertCopied(stream, mp3(stream))
        tearDown()
        assertConverted(stream, SourceFormat.Mp3, remembered = false)
    }

    /**
     * Native FLAC whose format changes within a connection cannot be read on by Media3's reader,
     * which looks for frames like the first: the connection fails or ends, and the recording goes
     * on with the format the next one brings.
     */
    @Test
    fun nativeFlacGoesOnAfterAReconnect() {
        val (first, _, third) = streamsOf(FLAC).map(::nativeFlac)
        assertGoesOnAfterAReconnect(first + third, third, "audio/flac")
    }

    /**
     * Native FLAC whose next connection brings another song, with a length, frame sizes and MD5
     * signature of its own in STREAMINFO: the same stream, whose recording goes on in its file.
     */
    @Test
    fun anotherFlacSongAfterAReconnectIsTheSameStream() {
        val (song, next) = streamsOf(FLAC).map(::nativeFlac)
        // In STREAMINFO, from 8: the smallest and largest frames, the length and the MD5 signature.
        val named =
            next.copyOf().also {
                it[14] = 100
                it[16] = 8
                ByteBuffer.wrap(it).putInt(22, 22_050)
                it.fill(1, 26, 42)
            }
        val rig = rig(canDecode = true)
        rig.server.answer(PATH) { n -> audio(if (n == 1) song else named, "audio/flac") }
        rig.play(rig.station(PATH))
        val row = rig.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { rig.server.requestsTo(PATH) == 2 }
        rig.runUntil { rig.exo.playbackState == Player.STATE_READY }
        rig.runUntilStopped(PATH, requests = 2)
        assertEquals(listOf(row.id), rig.recordings.current.map { it.id })

        val saved = checkNotNull(rig.stopRecording(row.id))

        assertEquals(framesOf(song) + framesOf(named), framesOf(saved))
        assertWhole(saved)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /** So does a stream that changes from MP3 to AAC, for which Media3's reader finds no frame. */
    @Test
    fun anotherCodecGoesOnAfterAReconnect() {
        val aac = repeated(fixture("lc.aac"), 5)
        assertGoesOnAfterAReconnect(stereo + aac, aac, "audio/mpeg")
    }

    /** The change comes with a reconnect: the recording goes on converted, the user is told. */
    @Test
    fun aChangeAfterAReconnectGoesOnConvertedAndIsNotRemembered() {
        val rig = rig(canDecode = true)
        rig.server.answer(PATH) { n -> audio(if (n == 1) stereo else mono, "audio/mpeg") }
        val station = rig.station(PATH)
        rig.play(station)
        val first = rig.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilMessage(PlayerMessage.FormatChangesConverted)
        rig.runUntilStopped(PATH, requests = 2)
        rig.runUntil { rig.recordings.current.size == 2 }

        val next = rig.recordings.current.single { it.id != first.id }
        assertEquals(SourceFormat.Mp3, next.convertedFrom)
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertEquals(
            "Only a change within a connection says that the station changes its format",
            null,
            rig.recordings.stationConversions.value.getValue(station.id).changedAt,
        )
        rig.stopRecording(next.id)
    }

    /**
     * Always convert had to copy the first format, which the phone cannot decode, and the recording
     * goes on converted in the one it can: nothing is said, as that is the user's own choice.
     */
    @Test
    fun aCopyThatAlwaysConvertHadToMakeGoesOnConvertedWithoutAMessage() {
        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        val vorbis = fixture("vorbis.ogg")
        val rig = rig(decoders = setOf(MimeTypes.AUDIO_OPUS))
        val first = rig.record(vorbis + fixture("opus.ogg"))

        rig.runUntil { rig.recordings.current.size == 2 }
        rig.runUntilTheWriterWakes(checkNotNull(real))

        assertEquals(packets(vorbis), framesOf(checkNotNull(rig.finished(first.id))))
        val converted = rig.recordings.current.single { it.id != first.id }
        assertEquals(SourceFormat.Opus, converted.convertedFrom)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
        rig.stopRecording(converted.id)
    }

    /**
     * Records [stream] on a phone that cannot decode it: one file for each of [files], each whole,
     * holding just those frames or packets, and nothing said.
     */
    private fun assertCopied(stream: ByteArray, files: List<List<List<Byte>>>) {
        val rig = rig(canDecode = false)
        rig.record(stream)

        rig.runUntil { rig.recordings.current.size == files.size }
        rig.player.stopRecording()
        rig.runUntil { rig.recordings.current.none { it.inProgress } }

        val saved = rig.recordings.current.sortedBy { it.id }
        assertEquals(files.map { it.size }, saved.map { framesOf(it).size })
        assertEquals(files, saved.map(::framesOf))
        saved.forEach(::assertWhole)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /**
     * Records [stream] on a phone that can decode it: the first file is a copy of the first of
     * [files], whole, and all the rest is converted in one second file; the user is told once.
     */
    private fun assertGoesOnConverted(stream: ByteArray, files: List<List<List<Byte>>>) {
        val rig = rig(canDecode = true)
        val first = rig.record(stream)

        rig.runUntil { rig.recordings.current.size == 2 }
        rig.runUntilTheWriterWakes(checkNotNull(real))

        val copied = checkNotNull(rig.finished(first.id))
        assertEquals(files.first(), framesOf(copied))
        assertWhole(copied)
        assertEquals(null, copied.convertedFrom)
        val converted = rig.recordings.current.single { it.id != first.id }
        assertEquals(RecordingFormat.Opus, converted.format)
        assertEquals(copied.format.name, converted.convertedFrom?.name)
        assertEquals(2, rig.recordings.current.size)
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertEquals(setOf(PlayerMessage.FormatChangesConverted), rig.player.messages.value)
        assertRemembered(true)
        rig.stopRecording(converted.id)
    }

    /**
     * Records [stream] with Always convert: one file through every change, without a message; the
     * station is [remembered] as one that changes its format.
     */
    private fun assertConverted(
        stream: ByteArray,
        from: SourceFormat,
        remembered: Boolean = true,
    ) {
        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        val rig = rig(canDecode = true)
        val row = rig.record(stream)
        rig.runUntilTheWriterWakes(checkNotNull(real))

        assertEquals(from, row.convertedFrom)
        assertEquals(listOf(row.id), rig.recordings.current.map { it.id })
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
        assertRemembered(remembered)
        rig.stopRecording(row.id)
    }

    /**
     * Records [changing], whose format Media3's reader for [type] cannot follow, then [next] on the
     * connection after: the recording goes on, copied, in a file that ends with [next].
     */
    private fun assertGoesOnAfterAReconnect(changing: ByteArray, next: ByteArray, type: String) {
        val rig = rig(canDecode = false)
        rig.server.answer(PATH) { n -> audio(if (n == 1) changing else next, type) }
        rig.play(rig.station(PATH))
        val first = rig.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { rig.server.requestsTo(PATH) == 2 }
        rig.runUntil { rig.exo.playbackState == Player.STATE_READY }
        rig.runUntilStopped(PATH, requests = 2)
        rig.runUntil { rig.recordings.current.size == 2 }
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        val second = rig.recordings.current.single { it.id != first.id }

        val saved = checkNotNull(rig.stopRecording(second.id))

        assertEquals(framesOf(next), framesOf(saved))
        assertWhole(saved)
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /** Plays [stream], records it from its start and runs until its connection has ended. */
    private fun PlayerRig<MediaStoreRecorder>.record(stream: ByteArray): Recording {
        val ogg = stream.copyOf(4).decodeToString() == "OggS"
        server.answer(PATH, audio(stream, if (ogg) "audio/ogg" else "audio/mpeg"))
        play(station(PATH))
        return startRecording().also { runUntilStopped(PATH, requests = 1) }
    }

    /** The rig, on a phone that can convert every format or, unless it [canDecode], none. */
    private fun rig(canDecode: Boolean): PlayerRig<MediaStoreRecorder> =
        rig(
            if (canDecode) {
                setOf(
                    MimeTypes.AUDIO_MPEG,
                    MimeTypes.AUDIO_OPUS,
                    MimeTypes.AUDIO_VORBIS,
                    MimeTypes.AUDIO_FLAC,
                )
            } else {
                emptySet()
            },
        )

    /** The rig, on a phone that can convert the formats it has [decoders] for. */
    private fun rig(decoders: Set<String>): PlayerRig<MediaStoreRecorder> {
        val encoders = ConvertedFormat.entries.associateWith { "c2.android.${it.name}.encoder" }
        val real =
            RealRecorder(
                flushEveryMs = 10,
                settings = settings,
                codecs = Codecs(decoders, encoders),
            )
        this.real = real
        return PlayerRig(real::make).also {
            rig = it
            // Read once, as a station first plays; read now, so that every recording has it.
            runBlocking { it.recorder.convertedFormats() }
        }
    }

    private fun assertRemembered(remembered: Boolean) {
        val stations = checkNotNull(rig).recordings.stationConversions
        checkNotNull(rig).runUntil { !remembered || stations.value.isNotEmpty() }
        assertEquals(remembered, stations.value.values.any { it.changedAt != null })
    }

    /** The file of [recording] is whole frames alone, and its duration is theirs. */
    private fun assertWhole(recording: Recording) {
        val bytes = checkNotNull(real).files.bytes(recording.uri)
        val whole = wholeFrames(bytes.inputStream(), recording.format)
        assertEquals(bytes.size.toLong(), whole.bytes)
        assertEquals(whole.durationUs, recording.duration.inWholeMicroseconds)
    }

    private fun framesOf(recording: Recording): List<List<Byte>> =
        framesOf(checkNotNull(real).files.bytes(recording.uri))

    private companion object {
        const val PATH = "/live"
        const val MONO = 3

        // Three streams, the first two with the same setup.
        val OPUS = fixture("opus-chained.ogg")
        val VORBIS = fixture("vorbis-chained.ogg")
        val FLAC = fixture("flac-chained.oga")

        /** The MP3 frames of each part of a stream, but the first Media3 loses at each change. */
        fun mp3(vararg parts: ByteArray): List<List<List<Byte>>> = parts.mapIndexed { i, part ->
            mp3Frames(part).drop(if (i == 0) 0 else 1).map { it.bytes.toList() }
        }

        /** The packets of a chain's first two streams, then those of its third. */
        fun ogg(chain: ByteArray): List<List<List<Byte>>> =
            streamsOf(chain).map(::packets).let { (first, second, third) ->
                listOf(first + second, third)
            }

        /** The audio packets of one Ogg stream; FLAC without the numbers a file gives anew. */
        fun packets(ogg: ByteArray): List<List<Byte>> {
            val packets = oggPackets(oggPages(ogg)).map { it.bytes }
            val headers = if (packets[0].decodeToString(1, 7) == "vorbis") 3 else 2
            val flac = packets[0].decodeToString(1, 5) == "FLAC"
            return packets.drop(headers).map { packet ->
                if (flac) flacFrames(packet, from = 0).single().withoutNumber.toList()
                else packet.toList()
            }
        }

        /** The frames or packets of a whole file or stream, whatever its format. */
        fun framesOf(file: ByteArray): List<List<Byte>> =
            when (file.copyOf(4).decodeToString()) {
                "OggS" -> packets(file)
                "fLaC" ->
                    flacFrames(file, flacFramesStart(file)).map { frame ->
                        assertTrue(frame.crc16Checks)
                        frame.withoutNumber.toList()
                    }
                else ->
                    if (file[1].toInt() and 6 == 0) adtsFrames(file).map { it.bytes.toList() }
                    else mp3Frames(file).map { it.bytes.toList() }
            }

        /** An Ogg FLAC stream as native FLAC: its STREAMINFO, as the last block, and its frames. */
        fun nativeFlac(ogg: ByteArray): ByteArray {
            val packets = oggPackets(oggPages(ogg)).map { it.bytes }
            val head = packets[0].copyOfRange(9, packets[0].size)
            head[4] = (head[4].toInt() or 0x80).toByte()
            return packets.drop(2).fold(head, ByteArray::plus)
        }
    }
}
