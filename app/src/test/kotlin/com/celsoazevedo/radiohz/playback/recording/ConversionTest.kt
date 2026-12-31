package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.transform
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, conversion: what a recording of each stream is saved as, with the settings and
 * what the phone's codecs offer; the record button for a format only conversion can record; the
 * player's state while converting; and the parts of the encoders' output the writers take apart.
 * The conversion itself needs real codecs, which only a device has (`ConversionDeviceTest`).
 */
@RunWith(AndroidJUnit4::class)
class ConversionTest {
    @get:Rule
    val shadowCodecs: ShadowMediaCodecConfig =
        ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val mp3 =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_MPEG)
            .setSampleRate(44_100)
            .setChannelCount(2)
            .build()
    private val mp2 = mp3.buildUpon().setSampleMimeType(MimeTypes.AUDIO_MPEG_L2).build()

    private val all = ConvertedFormat.entries.associateWith { "c2.android.${it.name}.encoder" }
    private val phone = Codecs(setOf(MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2), all)

    private val settings = MutableStateFlow(Settings())

    /**
     * How many times a reader of [settings] in the recorder, on a thread of its own, took a change.
     */
    private val changesTaken = AtomicInteger()
    private var real: RealRecorder? = null
    private var rig: PlayerRig<MediaStoreRecorder>? = null

    @After
    fun tearDown() {
        rig?.close()
        real?.close()
    }

    @Test
    fun automaticCopiesWhatTheFileCanHoldAndConvertsTheRest() {
        assertTrue(recordingWriter(mp3, Settings(), phone) is Mp3Writer)
        // Not known yet: copied all the same.
        assertTrue(recordingWriter(mp3, Settings(), null) is Mp3Writer)

        val converted = recordingWriter(mp2, Settings(), phone) as ConvertingWriter
        assertEquals(ConvertedFormat.Opus, converted.target)
        assertEquals(RecordingFormat.Opus, converted.format)
        assertEquals(96, converted.bitrateKbps)
    }

    /**
     * A station remembered for changing its format is converted from the start, as Always convert
     * would, where the phone can decode it; otherwise copied.
     */
    @Test
    fun aStationThatChangesItsFormatIsConverted() {
        assertTrue(recordingWriter(mp3, Settings(), phone, convert = true) is ConvertingWriter)
        assertTrue(recordingWriter(mp3, Settings(), Codecs(emptySet(), all), true) is Mp3Writer)
    }

    /**
     * A station whose format a copy cannot hold: the user is told once, as its first recording
     * starts, with the converted format named, and the row says what it was converted from.
     */
    @Test
    fun aStationThatMustBeConvertedIsToldOnce() {
        val rig = rig(phone)
        rig.server.answer("/live.mp2", audio(fixture("mp2-44k.mp2"), "audio/mpeg"))
        val station = rig.station("/live.mp2")
        rig.play(station, RecordingState.Available)

        val first = rig.startRecording()

        assertEquals(SourceFormat.Other, first.convertedFrom)
        rig.runUntilMessage(PlayerMessage.ConvertedToOpus)
        // The message can show before the row that counts it is written.
        rig.runUntil { rig.recordings.stationConversions.value[station.id] != null }
        assertEquals(
            StationConversion(station.id, conversionMessages = 1),
            rig.recordings.stationConversions.value[station.id],
        )
        // The codecs here are not real, so the conversion stops the recording.
        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)
        for (message in rig.player.messages.value) rig.player.messageShown(message)
        rig.runUntil { rig.player.messages.value.isEmpty() }

        val second = rig.startRecording()
        rig.stopRecording(second.id)
        assertTrue(PlayerMessage.ConvertedToOpus !in rig.player.messages.value)
        assertEquals(
            StationConversion(station.id, conversionMessages = 1),
            rig.recordings.stationConversions.value[station.id],
        )
    }

    /** With Always convert, the conversion is the user's choice, and nothing is said. */
    @Test
    fun alwaysConvertSaysNothingOfAStationThatMustBeConverted() {
        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        val rig = rig(phone)
        rig.server.answer("/live.mp2", audio(fixture("mp2-44k.mp2"), "audio/mpeg"))
        val station = rig.station("/live.mp2")
        rig.play(station, RecordingState.Available)

        rig.startRecording()
        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)

        assertEquals(setOf(PlayerMessage.RecordingInterrupted), rig.player.messages.value)
        assertNull(rig.recordings.stationConversions.value[station.id])
    }

    @Test
    fun alwaysConvertConvertsEveryStreamThePhoneCanDecode() {
        val always = Settings(recordingConversion = RecordingConversion.AlwaysConvert)

        val aac = always.copy(convertedFormat = ConvertedFormat.Aac, aacBitrate = 160)
        val toAac = recordingWriter(mp3, aac, phone) as ConvertingWriter
        assertEquals(RecordingFormat.Aac, toAac.format)
        assertEquals(160, toAac.bitrateKbps)

        val toFlac =
            recordingWriter(mp3, always.copy(convertedFormat = ConvertedFormat.Flac), phone)
                as ConvertingWriter
        assertEquals(RecordingFormat.Flac, toFlac.format)

        // A stream the device cannot decode is copied where it can be.
        assertTrue(recordingWriter(mp3, always, Codecs(emptySet(), all)) is Mp3Writer)
    }

    /** An encoder the phone lacks: the next of Opus, AAC and FLAC that it has. */
    @Test
    fun aMissingEncoderFallsBackInTheOrderOpusAacFlac() {
        val noOpus = Codecs(setOf(MimeTypes.AUDIO_MPEG_L2), all - ConvertedFormat.Opus)
        assertEquals(
            ConvertedFormat.Aac,
            (recordingWriter(mp2, Settings(), noOpus) as ConvertingWriter).target,
        )
        val flacOnly =
            Codecs(setOf(MimeTypes.AUDIO_MPEG_L2), all.filterKeys { it == ConvertedFormat.Flac })
        val writer =
            recordingWriter(mp2, Settings(convertedFormat = ConvertedFormat.Aac), flacOnly)
                as ConvertingWriter
        assertEquals(ConvertedFormat.Flac, writer.target)
        assertEquals(0, writer.bitrateKbps)
    }

    /** Only a format the phone lists a decoder for, with some encoder, can be converted. */
    @Test
    fun withoutADecoderOrAnEncoderAFormatCannotBeRecorded() {
        assertNull(recordingWriter(mp2, Settings(), Codecs(setOf(MimeTypes.AUDIO_MPEG), all)))
        assertNull(
            recordingWriter(mp2, Settings(), Codecs(setOf(MimeTypes.AUDIO_MPEG_L2), emptyMap())),
        )
        assertNull(recordingWriter(mp2, Settings(), null))
    }

    /**
     * Formats: MPEG Layer II, which no writer holds, can be recorded where the phone decodes it,
     * converted to Opus: the file is Ogg Opus. The codecs here are not real, so the conversion
     * fails, and the recording stops with a message, as a file that cannot be written does.
     */
    @Test
    fun aFormatThePhoneCanDecodeIsRecordedByConverting() {
        val rig = rig(phone)
        rig.server.answer("/live.mp2", audio(fixture("mp2-44k.mp2"), "audio/mpeg"))
        rig.play(rig.station("/live.mp2"), RecordingState.Available)

        val recording = rig.startRecording()

        assertEquals(RecordingFormat.Opus, recording.format)
        assertEquals("audio/ogg", checkNotNull(real).files.mimeType(recording.uri))
        assertEquals("20261206-183000_Harbour_Jazz.opus", rig.recordings.fileName(recording.id))
        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)
        assertEquals(RecordingState.Available, rig.player.state.value.recording)
    }

    /** Without an encoder, MPEG Layer II cannot be recorded, as without a decoder. */
    @Test
    fun noEncoderLeavesTheFormatUnrecordable() {
        val rig = rig(Codecs(setOf(MimeTypes.AUDIO_MPEG_L2), emptyMap()))
        rig.server.answer("/live.mp2", audio(fixture("mp2-44k.mp2"), "audio/mpeg"))

        rig.play(rig.station("/live.mp2"), RecordingState.UnsupportedFormat)
    }

    /** Settings: a change during a recording applies from the next recording. */
    @Test
    fun aChangeOfTheSettingsAppliesFromTheNextRecording() {
        val rig = rig(phone)
        rig.server.answer("/live.mp3", audio(fixture("mp3-44k.mp3"), "audio/mpeg"))
        rig.play(rig.station("/live.mp3"))
        val first = rig.startRecording()

        settings.value = Settings(recordingConversion = RecordingConversion.AlwaysConvert)
        rig.runUntil { changesTaken.get() >= settings.subscriptionCount.value }

        assertEquals(RecordingFormat.Mp3, first.format)
        assertNull(first.convertedFrom)
        rig.stopRecording(first.id)
        val second = rig.startRecording()
        assertEquals(RecordingFormat.Opus, second.format)
        assertEquals(SourceFormat.Mp3, second.convertedFrom)
    }

    /** Android 10's FLAC encoder may give several frames at once: each is taken apart. */
    @Test
    fun flacFramesInOneBufferAreTakenApart() {
        val file = fixture("flac.flac")
        val audio = file.copyOfRange(metadataEnd(file), file.size)

        val frames = flacFrames(audio)

        assertTrue("Several frames: ${frames.size}", frames.size > 2)
        assertArrayEquals(audio, frames.reduce { a, b -> a + b })
        var samples = 0L
        frames.forEachIndexed { i, frame ->
            val header = checkNotNull(flacFrameHeader(frame, frame.size))
            assertEquals(if (header.variable) samples else i.toLong(), header.number)
            samples += header.blockSize
        }
        assertEquals(totalSamples(file), samples)
        val damaged = audio.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertThrows { flacFrames(damaged) }
        assertThrows { flacFrames(audio.copyOf(audio.size - 1)) }
    }

    @Test
    fun everyEncodingOfADecodersSamplesIsRead() {
        val samples = listOf(-1f, -0.5f, 0f, 0.25f, 0.5f)
        val encodings =
            mapOf(
                C.ENCODING_PCM_16BIT to 2,
                C.ENCODING_PCM_24BIT to 3,
                C.ENCODING_PCM_32BIT to 4,
                C.ENCODING_PCM_FLOAT to 4,
            )
        for ((encoding, size) in encodings) {
            val buffer =
                ByteBuffer.allocate(samples.size * size).order(ByteOrder.LITTLE_ENDIAN).also {
                    for (sample in samples) {
                        // Little-endian: a sample's highest bytes are its last.
                        val whole = (sample * 2_147_483_648f).toInt()
                        if (encoding == C.ENCODING_PCM_FLOAT) it.putFloat(sample)
                        else for (i in 4 - size until 4) it.put((whole shr (8 * i)).toByte())
                    }
                    it.flip()
                }
            assertEquals("Encoding $encoding", samples, pcmFloats(buffer, encoding).toList())
        }
    }

    /**
     * Android's Opus encoder gives its configuration as records of a marker, a length in the
     * phone's byte order and the data: the identification header is the `AOPUSHDR` record's.
     */
    @Test
    fun theOpusHeaderIsFoundInTheEncodersConfiguration() {
        val head = OPUS_HEAD + ByteArray(11) { it.toByte() }
        assertArrayEquals(head, opusHeadOf(head))

        val records = ByteBuffer.allocate(3 * 16 + head.size + 16).order(ByteOrder.nativeOrder())
        records.put("AOPUSHDR".toByteArray()).putLong(head.size.toLong()).put(head)
        records.put("AOPUSDLY".toByteArray()).putLong(8).putLong(6_500_000)
        records.put("AOPUSPRL".toByteArray()).putLong(8).putLong(80_000_000)
        assertArrayEquals(head, opusHeadOf(records.array()))

        assertNull(opusHeadOf("AOPUSDLY".toByteArray() + ByteArray(16)))
        assertNull(opusHeadOf(ByteArray(3)))
    }

    /**
     * Uncompressed audio, which the relay sends: WAV's header, of a stream with no end, its sizes
     * agreeing as Android's own extractor asks, and the 16-bit samples, little-endian for WAV and
     * big-endian for L16, rounded and clipped.
     */
    @Test
    fun uncompressedAudioIsLaidOutAsEachFormHasIt() {
        val header = ByteBuffer.wrap(wavHeader(48_000, 2)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(WAV_HEADER_BYTES, header.capacity())
        fun text(at: Int) = String(header.array(), at, 4, Charsets.US_ASCII)
        assertEquals(listOf("RIFF", "WAVE", "fmt ", "data"), listOf(0, 8, 12, 36).map(::text))
        assertEquals(-1, header.getInt(4))
        assertEquals(16, header.getInt(16))
        assertEquals(1.toShort(), header.getShort(20))
        assertEquals(2.toShort(), header.getShort(22))
        assertEquals(48_000, header.getInt(24))
        assertEquals(192_000, header.getInt(28))
        assertEquals(4.toShort(), header.getShort(32))
        assertEquals(16.toShort(), header.getShort(34))
        // Android's extractor takes no chunk larger than what the RIFF size leaves after it.
        assertEquals(header.getInt(4).toUInt() - 36u, header.getInt(40).toUInt())

        val samples = floatArrayOf(0f, 0.5f, -1f, 2f, -2f)
        val little = byteArrayOf(0, 0, 0, 0x40, 0, -128, -1, 0x7F, 0, -128)
        assertArrayEquals(little, pcm16Bytes(samples, bigEndian = false))
        val big = byteArrayOf(0, 0, 0x40, 0, -128, 0, 0x7F, -1, -128, 0)
        assertArrayEquals(big, pcm16Bytes(samples, bigEndian = true))
    }

    private fun rig(codecs: Codecs): PlayerRig<MediaStoreRecorder> {
        val followed = settings.transform {
            emit(it)
            if (it != Settings()) changesTaken.incrementAndGet()
        }
        val recorder = RealRecorder(settings = followed, codecs = codecs).also { real = it }
        return PlayerRig(recorder::make).also { rig = it }
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (_: IOException) {
            return
        }
        throw AssertionError("No IOException")
    }

    /** Where a native FLAC file's metadata blocks end and its frames begin. */
    private fun metadataEnd(file: ByteArray): Int {
        var at = 4
        while (true) {
            val last = file[at].toInt() and 0x80 != 0
            val length =
                (file[at + 1].toInt() and 0xFF shl 16) or
                    (file[at + 2].toInt() and 0xFF shl 8) or
                    (file[at + 3].toInt() and 0xFF)
            at += 4 + length
            if (last) return at
        }
    }

    /** STREAMINFO's 36-bit total samples. */
    private fun totalSamples(file: ByteArray): Long {
        var total = (file[21].toLong() and 0x0F)
        for (i in 22..25) total = (total shl 8) or (file[i].toLong() and 0xFF)
        return total
    }
}
