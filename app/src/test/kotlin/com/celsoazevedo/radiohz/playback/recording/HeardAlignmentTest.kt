package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.test.utils.robolectric.IdlingMediaCodecAdapterFactory
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.text
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import mockwebserver3.MockResponse
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowAudioTrack

/**
 * docs/playback.md, capture and audio offload: frames are read ahead of the sound, and a recording
 * holds what was heard: it starts with the frame playing at Record and ends with the frame playing
 * at Stop, decoded or offloaded, and Record changes nothing the player does. The output's playing
 * position is the test's to set, and moves on with Media3's clock as it plays ([HeardOutput]); the
 * frames' times are worked out from the source.
 *
 * Record and Stop are pressed half a second after the renderer last gave the position, as between
 * two runs of Media3's playback loop, which runs about once a second while offloaded: the player's
 * own position is that much behind the sound then ([pressLater]).
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class HeardAlignmentTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val output = HeardOutput()
    private var ring = FrameRing()
    /** The decoders' adapters, which a test may choose before it plays. */
    private var codecAdapters: (Context, Clock) -> MediaCodecAdapter.Factory =
        ::IdlingMediaCodecAdapterFactory
    private val real by lazy {
        RealRecorder(audioSink = { output }, ring = ring, codecAdapters = codecAdapters)
    }
    private val rig by lazy { PlayerRig(real::make) }

    private val mp3 = mp3Frames(fixture("mp3-44k.mp3"))
    private val aac = adtsFrames(fixture("lc.aac"))

    /** What reached the output and the player: `offloaded`, `decoder`, `enabled`. */
    private val events = CopyOnWriteArrayList<String>()
    /** Frames each decoder took before the audio renderer was disabled. */
    private val decodedBeforeDisabled = CopyOnWriteArrayList<Int>()

    private val written = ShadowAudioTrack.OnAudioDataWrittenListener { track: AudioTrack, _, _ ->
        if (track.isOffloadedPlayback) events += "offloaded"
    }

    private fun watch() {
        ShadowAudioTrack.addAudioDataListener(written)
        rig.exo.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    events += "decoder"
                }

                override fun onAudioEnabled(
                    eventTime: AnalyticsListener.EventTime,
                    decoderCounters: DecoderCounters,
                ) {
                    events += "enabled"
                }

                override fun onAudioDisabled(
                    eventTime: AnalyticsListener.EventTime,
                    decoderCounters: DecoderCounters,
                ) {
                    decodedBeforeDisabled += decoderCounters.queuedInputBufferCount
                }
            },
        )
    }

    @After
    fun tearDown() {
        ShadowAudioTrack.removeAudioDataListener(written)
        rig.close()
        real.close()
    }

    /**
     * Decoded: the whole stream is read before Record, as Media3 reads ahead, yet the file starts
     * with the frame playing at Record and ends with the frame playing at Stop.
     */
    @Test
    fun decodedTheFileHoldsWhatWasHeardFromRecordToStop() {
        val frames = repeatedFrames(mp3, 10)
        rig.server.answer(PATH, audio(frames.join(), "audio/mpeg"))
        rig.play(rig.station(PATH))
        rig.runUntil { framesDecoded() >= frames.size }
        rig.runUntil { output.writtenUntilUs(MP3_US) >= frameUs(MP3_US, 300) }

        val recorded = record(from = frameUs(MP3_US, 100), to = frameUs(MP3_US, 250), MP3_US)

        assertTrue("Half a second after the position given", recorded.first > 100)
        assertArrayEquals(frames.subList(recorded.first, recorded.last + 1).join(), recorded.file)
    }

    /**
     * Offloaded: Record leaves the audio offloaded, with no decoder set up and the track not
     * selected again, and the file holds what was heard, though everything loaded was written to
     * the offloaded track before Record.
     */
    @Test
    fun offloadedRecordLeavesOffloadOnAndTheFileHoldsWhatWasHeard() {
        phoneOffloads(AudioFormat.ENCODING_MP3)
        watch()
        val frames = repeatedFrames(mp3, 10)
        rig.server.answer(PATH, audio(frames.join(), "audio/mpeg"))
        rig.play(rig.station(PATH))
        assertTrue("Offloaded", rig.holdsSoon { "offloaded" in events })
        rig.runUntil { output.writtenUntilUs(MP3_US) >= frameUs(MP3_US, 300) }
        val beforeRecord = events.size

        val recorded = record(from = frameUs(MP3_US, 100), to = frameUs(MP3_US, 250), MP3_US)

        assertEquals(
            "No decoder and no new selection from Record to the end of the recording",
            emptyList<String>(),
            events.drop(beforeRecord).filter { it != "offloaded" },
        )
        assertEquals(
            AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED,
            rig.exo.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode,
        )
        assertEquals(PlayerStatus.Playing, rig.player.state.value.status)
        assertTrue("Half a second after the position given", recorded.first > 100)
        assertArrayEquals(frames.subList(recorded.first, recorded.last + 1).join(), recorded.file)
    }

    /**
     * HLS from a multivariant playlist, which gives no sample rate: the track starts decoded, and
     * once the real format is known Media3 selects it again, offloaded, and reads again what it had
     * read ahead. Recording from the first frame across that, no frame is in the file twice.
     *
     * The decoder's input buffers come from a thread of its own, which on a busy machine may give
     * none before Media3 acts on the real format: it would then select the track again with no
     * frame read, and none read twice. So the decoder lets that thread catch up whenever it has no
     * input buffer to give ([inputBuffersAtOnce]), and takes the first frame as soon as it starts.
     */
    @Test
    fun theRealFormatsNewSelectionReadsFramesAgainAndNoneIsRecordedTwice() {
        codecAdapters = ::inputBuffersAtOnce
        phoneOffloads(AudioFormat.ENCODING_AAC_LC)
        watch()
        serveHls()
        rig.play(rig.station(MULTIVARIANT_PLAYLIST, hls = true))
        hear(0)
        val (inProgress, firstUs) = startRecording()

        assertTrue(
            "Offloaded once the real format was known",
            rig.holdsSoon { "offloaded" in events },
        )
        assertTrue("Selected again", events.count { it == "enabled" } >= 2)
        // Read again and written to the offloaded track to its end before the sound gets there.
        rig.runUntil { output.writtenUntilUs(AAC_US) >= (aac.size * AAC_US).toLong() - 1000 }
        hear(frameUs(AAC_US, 100))
        val (recording, lastUs) = stopRecording(inProgress)

        val first = (firstUs / AAC_US).toInt()
        val last = minOf((lastUs / AAC_US).toInt(), aac.size - 1)
        val decoded = decodedBeforeDisabled.sum()
        val offloaded = output.accessUnitsWritten.get()
        assertTrue(
            "Read again: $decoded decoded, then $offloaded of ${aac.size} offloaded",
            decoded > 0 && decoded + offloaded > aac.size,
        )
        assertArrayEquals(aac.subList(first, last + 1).join(), real.files.bytes(recording.uri))
    }

    /**
     * Time base: a live HLS stream's window moves along its period as the playlist slides, so the
     * player's position, in the window, is not the frames' time, in the period. The file still ends
     * with the frame playing at Stop.
     */
    @Test
    fun aLiveHlsWindowThatMovesStillEndsTheFileWithTheFrameHeard() {
        serveLiveHls()
        rig.play(rig.station(LIVE_PLAYLIST, hls = true))
        rig.runUntil {
            rig.server.requestsTo("/live/seg${SEGMENTS - 1}.aac") > 0 && !rig.exo.isLoading
        }
        val window = rig.exo.currentTimeline.getWindow(0, Timeline.Window())
        assertTrue("The window has moved", window.positionInFirstPeriodUs > 0)
        val first = 9 * FRAMES_PER_SEGMENT + 5
        val last = 10 * FRAMES_PER_SEGMENT + 20
        rig.runUntil { output.writtenUntilUs(AAC_US) >= frameUs(AAC_US, last + 30) }

        val recorded = record(from = frameUs(AAC_US, first), to = frameUs(AAC_US, last), AAC_US)

        assertArrayEquals(
            (recorded.first..recorded.last).map { aac[it % aac.size] }.join(),
            recorded.file,
        )
    }

    /**
     * Over the ring's bound, the oldest frames read are heard as they make room: a recording
     * started then begins at the oldest frame kept, later than what plays.
     */
    @Test
    fun overTheRingsBoundTheRecordingStartsAtTheOldestFrameKept() {
        ring = FrameRing(capacityBytes = 20_000)
        val frames = repeatedFrames(mp3, 2)
        rig.server.answer(PATH, audio(frames.join(), "audio/mpeg"))
        rig.play(rig.station(PATH))
        rig.runUntil { framesDecoded() >= frames.size }

        val file = record(from = 0, to = frameUs(MP3_US, frames.size - 1), MP3_US).file

        val kept =
            frames.size - (frames.indices.first { frames.drop(it).join().contentEquals(file) })
        assertTrue("Some frames made room: $kept of ${frames.size} kept", kept < frames.size)
        assertTrue(frames.takeLast(kept).sumOf { it.size } <= 20_000)
    }

    /**
     * Over the ring's bound while recording, frames read make room by hearing the oldest, which are
     * written: a recording stopped then ends with frames nobody heard yet, at most the ring's bytes
     * of them.
     */
    @Test
    fun overTheRingsBoundTheRecordingEndsWithFramesNotHeardYet() {
        ring = FrameRing(capacityBytes = 20_000)
        val frames = repeatedFrames(mp3, 4)
        rig.server.answer(PATH, audio(frames.join(), "audio/mpeg"))
        output.writeLimitUs = frameUs(MP3_US, 30)
        rig.play(rig.station(PATH))
        rig.runUntil { framesDecoded() >= 30 }
        hear(frameUs(MP3_US, 5))
        val (inProgress, firstUs) = startRecording()

        output.writeLimitUs = Long.MAX_VALUE
        rig.runUntil { framesDecoded() >= frames.size }
        val (recording, lastUs) = stopRecording(inProgress)

        val file = real.files.bytes(recording.uri)
        val first = (firstUs / MP3_US).toInt()
        val count = mp3Frames(file).size
        assertArrayEquals(frames.subList(first, first + count).join(), file)
        val unheard = first + count - 1 - (lastUs / MP3_US).toInt()
        assertTrue("Ends with $unheard frames not heard yet", unheard > 0)
        // What the ring still held at Stop, the newest frames, up to its bytes, is all that is not
        // in the file.
        val held = frames.drop(first + count).sumOf { it.size }
        assertTrue("The ring held $held bytes", held in 20_000 - 2 * frames[0].size..20_000)
    }

    /**
     * Pause, reconnects: what was read before the break and not heard is not recorded, and the next
     * connection's frames, whose times start again, follow what was heard.
     */
    @Test
    fun aBreakDropsWhatWasNotHeardAndTheNextConnectionFollows() {
        // The break is a pause, which holds the recording only with this on.
        rig.continueAfterPause(true)
        val frames = repeatedFrames(mp3, 4)
        rig.server.answer(PATH, audio(frames.join(), "audio/mpeg"))
        rig.play(rig.station(PATH))
        rig.runUntil { framesDecoded() >= frames.size }
        hear(frameUs(MP3_US, 20))
        val (inProgress, firstUs) = startRecording()
        hear(frameUs(MP3_US, 60))

        rig.player.pause()
        rig.runUntilStatus(PlayerStatus.Paused)
        val pausedUs = output.heardUs
        rig.player.play()
        rig.runUntil { rig.server.requestsTo(PATH) == 2 }
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { framesDecoded() >= frames.size }
        hear(frameUs(MP3_US, 30))
        val (recording, lastUs) = stopRecording(inProgress, newStream = true)

        // Play goes on with the first connection's audio until the second takes its place.
        val first = (firstUs / MP3_US).toInt()
        val heard =
            assertHeardThenFromTheStart(real.files.bytes(recording.uri), frames, first, lastUs)
        assertTrue("At least to the break: $heard", first + heard >= (pausedUs / MP3_US).toInt())
    }

    /**
     * Frames read again: Media3 recovers by itself from an output that fails, as when Android tears
     * an offloaded track down, by selecting the track again and seeking to where the sound is. A
     * station cannot seek, so its stream loads again from the start, in the same period, its times
     * starting again. The recording goes on in the same file with the reloaded stream as it is
     * heard.
     */
    @Test
    fun aStreamLoadedAgainAfterTheOutputFailsGoesOnInTheSameFile() {
        val frames = repeatedFrames(mp3, 4)
        rig.server.answer(PATH) {
            // A live station's stream never ends; this one does, and its end would be opened again
            // underneath, its requests mixed with Media3's own reload. Off, as the player turns it
            // off after Keep trying for, the end reaches Media3 as the end of what it loads.
            rig.connections.underneath = false
            liveStream(frames.join())
        }
        // Writes wait, so that some are left to fail once the recording is under way.
        output.writeLimitUs = frameUs(MP3_US, 150)
        rig.play(rig.station(PATH))
        rig.runUntil { output.writtenUntilUs(MP3_US) >= frameUs(MP3_US, 100) }
        hear(frameUs(MP3_US, 20))
        val (inProgress, firstUs) = startRecording()
        hear(frameUs(MP3_US, 60))

        output.failNextWrite = true
        output.writeLimitUs = Long.MAX_VALUE
        // Media3's own request: the app would wait on its timers, which do not move here, before
        // connecting again.
        rig.runUntil { rig.server.requestsTo(PATH) == 2 }
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { output.writtenUntilUs(MP3_US) >= frameUs(MP3_US, 60) }
        hear(frameUs(MP3_US, 30))
        val (recording, lastUs) = stopRecording(inProgress, newStream = true)

        val first = (firstUs / MP3_US).toInt()
        val heard =
            assertHeardThenFromTheStart(real.files.bytes(recording.uri), frames, first, lastUs)
        assertTrue("Heard before the output failed: $heard", first + heard >= 60)
    }

    /**
     * Pause, reconnects and format changes: a load again from the start is not within one
     * connection. A station's AAC changes from 44.1 kHz stereo to 48 kHz mono, and the recording
     * goes on in its next file; then the output fails, and the stream, loaded again from the start,
     * brings 44.1 kHz stereo again: as it is heard, the file of the mono frames ends with them, and
     * the recording goes on in another.
     */
    @Test
    fun anotherFormatAfterALoadAgainFromTheStartGoesOnInANewFile() {
        val changeUs = (aac.size * AAC_US).toLong()
        rig.server.answer(AAC_PATH) {
            // As in the test above: the end reaches Media3 as the end of what it loads.
            rig.connections.underneath = false
            liveStream(fixture("aac-change.aac"), "audio/aac")
        }
        // Writes wait, so that some are left to fail once the second format is heard.
        output.writeLimitUs = changeUs + (30 * MONO_US).toLong()
        rig.play(rig.station(AAC_PATH))
        rig.runUntil { output.writtenUntilUs(MONO_US) >= changeUs + 20 * MONO_US }
        hear(frameUs(AAC_US, 20))
        val (inProgress, _) = startRecording()
        hear(changeUs + (10 * MONO_US).toLong())
        rig.runUntil { rig.recordings.current.size == 2 }
        val next = rig.recordings.current.first { it.id != inProgress.id }

        output.failNextWrite = true
        output.writeLimitUs = Long.MAX_VALUE
        rig.runUntil { rig.server.requestsTo(AAC_PATH) == 2 }
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { output.writtenUntilUs(AAC_US) >= frameUs(AAC_US, 30) }
        hear(frameUs(AAC_US, 10))
        rig.runUntil { rig.recordings.current.size == 3 }

        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        val last = rig.recordings.current.single { it.inProgress }
        assertEquals(setOf(3 to 1), formatsIn(checkNotNull(rig.finished(next.id))))
        assertEquals(setOf(4 to 2), formatsIn(checkNotNull(rig.stopRecording(last.id))))
        assertEquals(emptySet<PlayerMessage>(), rig.player.messages.value)
    }

    /**
     * Pause, reconnects and format changes: AAC whose format changes within one connection, here at
     * an HLS discontinuity to AAC+, ends the file as it is heard, not as it is read: every frame
     * heard before it is in the file, and none after; the recording goes on in the next file, from
     * the first frame of the new format.
     */
    @Test
    fun aFormatChangeWithinAConnectionEndsTheFileAsItIsHeard() {
        val he = adtsFrames(fixture("he.aac"))
        val first = (0 until 2 * FRAMES_PER_SEGMENT).map { aac[it] }
        servePackedSegments(listOf(first.subList(0, 43), first.subList(43, 86), he.take(40)))
        rig.play(rig.station(PACKED_PLAYLIST, hls = true))
        rig.runUntil { framesDecoded() >= first.size + 20 }
        hear(0)
        val (inProgress, firstUs) = startRecording()

        hear(frameUs(AAC_US, 60))
        assertEquals(
            "The new format is read, not heard",
            RecordingState.InProgress,
            rig.recorder.state.value,
        )
        assertTrue(rig.player.messages.value.isEmpty())
        hear(frameUs(AAC_US, first.size) + 100_000)
        rig.runUntil { rig.recordings.current.size == 2 }
        val recording = checkNotNull(rig.finished(inProgress.id))

        assertArrayEquals(
            first.drop((firstUs / AAC_US).toInt()).join(),
            real.files.bytes(recording.uri),
        )
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        assertTrue(rig.player.messages.value.isEmpty())
        val next = rig.recordings.current.first { it.id != inProgress.id }
        rig.player.stopRecording()
        val nextFile = real.files.bytes(checkNotNull(rig.finished(next.id)).uri)
        val heard = he.take(40).join()
        assertTrue("Starts with the new format", nextFile.isNotEmpty())
        assertArrayEquals(heard.copyOf(nextFile.size), nextFile)
    }

    /**
     * The sampling frequencies, as ADTS numbers them, and channels of the frames of [recording].
     */
    private fun formatsIn(recording: Recording): Set<Pair<Int, Int>> =
        adtsFrames(real.files.bytes(recording.uri))
            .map { it.samplingIndex to it.channelConfig }
            .toSet()

    /**
     * Serves [segments] of ADTS frames as HLS packed audio, each after a discontinuity, its time
     * following the one before at 44.1 kHz.
     */
    private fun servePackedSegments(segments: List<List<AdtsFrame>>) {
        val playlist =
            StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n")
                .append("#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-MEDIA-SEQUENCE:0\n")
        var frames = 0
        segments.forEachIndexed { n, segment ->
            val timestamp = frames * 1024L * 90_000 / 44_100
            rig.server.answer(
                "/packed/seg$n.aac",
                audio(id3Timestamp(timestamp) + segment.join(), "audio/aac"),
            )
            if (n > 0) playlist.append("#EXT-X-DISCONTINUITY\n")
            playlist.append("#EXTINF:1.0,\nseg$n.aac\n")
            frames += segment.size
        }
        playlist.append("#EXT-X-ENDLIST\n")
        rig.server.answer(PACKED_PLAYLIST, text(playlist.toString(), HLS_TYPE))
    }

    /** A station's stream: its length not known, so Media3 takes it as live and cannot seek. */
    private fun liveStream(bytes: ByteArray, type: String = "audio/mpeg"): MockResponse =
        MockResponse.Builder()
            .addHeader("Content-Type", type)
            .chunkedBody(Buffer().write(bytes), 4096)
            .build()

    /**
     * A recording's file, and the frames playing at Record and at Stop, by their index in the
     * stream.
     */
    private class Recorded(val file: ByteArray, val first: Int, val last: Int)

    /**
     * Hears to [from], records, hears to [to], stops, and returns the file, with the frames of
     * [frameUs] each playing at the presses.
     */
    private fun record(from: Long, to: Long, frameUs: Double): Recorded {
        hear(from)
        val (inProgress, firstUs) = startRecording()
        hear(to)
        val (recording, lastUs) = stopRecording(inProgress)
        return Recorded(
            real.files.bytes(recording.uri),
            (firstUs / frameUs).toInt(),
            (lastUs / frameUs).toInt(),
        )
    }

    /** Presses Record later ([pressLater]) and returns the row and where the sound was. */
    private fun startRecording(): Pair<Recording, Long> {
        val atUs = pressLater { rig.player.startRecording() }
        rig.runUntil { rig.recordings.current.any { it.inProgress } }
        return rig.recordings.current.first { it.inProgress } to atUs
    }

    /**
     * Presses Stop later ([pressLater]) and returns the saved row and where the sound was. After a
     * new stream, the fake output's position is not Media3's to the frame ([assertFromTheStart]),
     * so with [newStream] the player is not checked to be behind it.
     */
    private fun stopRecording(
        inProgress: Recording,
        newStream: Boolean = false,
    ): Pair<Recording, Long> {
        val atUs = pressLater(behind = !newStream) { rig.player.stopRecording() }
        return checkNotNull(rig.finished(inProgress.id)) to atUs
    }

    /**
     * The sound plays to [positionUs], in the period's time, or where it is if later, and on from
     * there, and the renderer has given the player that position.
     */
    private fun hear(positionUs: Long) {
        output.follow(rig.mediaClock)
        // The sound may be past it already: it moved on while the test waited.
        val toUs = maxOf(positionUs, output.heardUs)
        output.heardUs = toUs
        // Past it, so that the renderer has given a position since the sound started playing.
        rig.runUntil { rig.exo.isPlaying && playerPositionUs() > toUs }
    }

    /**
     * Does [press] half a second later than now, with Media3's playback loop held so that the
     * renderer gives no position meanwhile, and returns where the sound was at the press, in the
     * period's time.
     */
    private fun pressLater(behind: Boolean = true, press: () -> Unit): Long {
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        Handler(rig.exo.playbackLooper).post {
            held.countDown()
            release.await()
        }
        held.await()
        try {
            rig.mediaClock.advanceTime(PRESS_LATER_MS)
            val atUs = output.heardUs
            if (behind) {
                assertTrue("The player is behind the sound", playerPositionUs() < atUs - 400_000)
            }
            press()
            return atUs
        } finally {
            release.countDown()
        }
    }

    /**
     * The [file] is the stream's [frames] from frame [first], as heard, then the stream from its
     * start again, after a reconnect or a reload ([assertFromTheStart]). Returns how many frames
     * came before.
     */
    private fun assertHeardThenFromTheStart(
        file: ByteArray,
        frames: List<ByteArray>,
        first: Int,
        stopUs: Long,
    ): Int {
        val ends = mp3Frames(file).runningFold(0) { end, frame -> end + frame.bytes.size }
        val split =
            ends.indices.firstOrNull { n ->
                first + n <= frames.size &&
                    frames.subList(first, first + n).join().contentEquals(file.copyOf(ends[n])) &&
                    fromTheStart(file.copyOfRange(ends[n], file.size), frames) > 0
            }
        checkNotNull(split) { "Not what was heard, then the stream from its start" }
        assertFromTheStart(file.copyOfRange(ends[split], file.size), frames, stopUs)
        return split
    }

    /**
     * [part] is the stream's [frames] from its start, after a reconnect or a reload, up to about
     * the frame playing at [stopUs]. After a new stream, the fake output's position and Media3's
     * agree only within a few frames, so its end is not checked to the frame.
     */
    private fun assertFromTheStart(part: ByteArray, frames: List<ByteArray>, stopUs: Long) {
        val count = fromTheStart(part, frames)
        val expected = (stopUs / MP3_US).toInt() + 1
        assertTrue(
            "From the start: $count frames, about $expected",
            count in expected - 20..expected + 20,
        )
    }

    /** How many of the stream's [frames] from its start [part] is, or 0 if it is not that. */
    private fun fromTheStart(part: ByteArray, frames: List<ByteArray>): Int {
        if (part.isEmpty() || part[0] != 0xFF.toByte()) return 0
        val count = mp3Frames(part).size
        return if (frames.subList(0, count).join().contentEquals(part)) count else 0
    }

    /** The player's position in the period's time, as Media3 last worked it out. */
    private fun playerPositionUs(): Long {
        val window = rig.exo.currentTimeline.getWindow(0, Timeline.Window())
        return rig.exo.currentPosition * 1000 + window.positionInFirstPeriodUs
    }

    private fun framesDecoded(): Int {
        val counters = rig.exo.audioDecoderCounters ?: return 0
        counters.ensureUpdated()
        return counters.queuedInputBufferCount
    }

    /** Serves the AAC of lc.aac as HLS in MPEG-TS, behind a multivariant playlist. */
    private fun serveHls() {
        listOf("seg0.ts", "seg1.ts", "seg2.ts", "seg3.ts", "index.m3u8").forEach { name ->
            val type = if (name.endsWith(".ts")) "video/mp2t" else HLS_TYPE
            rig.server.answer("/hls/$name", audio(fixture("hls-ts/$name"), type))
        }
        rig.server.answer(
            MULTIVARIANT_PLAYLIST,
            text(
                "#EXTM3U\n" +
                    "#EXT-X-STREAM-INF:BANDWIDTH=140000,CODECS=\"mp4a.40.2\"\n" +
                    "index.m3u8\n",
                HLS_TYPE,
            ),
        )
    }

    /**
     * Serves a live HLS stream of [SEGMENTS] packed-audio segments of [FRAMES_PER_SEGMENT] frames
     * of lc.aac, over and over, each segment's time in its ID3 tag. Each request of the playlist
     * gives a window of [WINDOW] segments one segment later than the one before, until the last,
     * which ends the stream.
     */
    private fun serveLiveHls() {
        for (segment in 0 until SEGMENTS) {
            val firstFrame = segment * FRAMES_PER_SEGMENT
            val timestamp = firstFrame * 1024L * 90_000 / 44_100
            val frames =
                (firstFrame until firstFrame + FRAMES_PER_SEGMENT).map { aac[it % aac.size] }
            rig.server.answer(
                "/live/seg$segment.aac",
                audio(id3Timestamp(timestamp) + frames.join(), "audio/aac"),
            )
        }
        rig.server.answer(LIVE_PLAYLIST) { request ->
            val start = minOf(request - 1, SEGMENTS - WINDOW)
            val playlist = StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n")
            playlist.append("#EXT-X-MEDIA-SEQUENCE:$start\n")
            for (segment in start until start + WINDOW) {
                playlist.append("#EXTINF:0.998458,\nseg$segment.aac\n")
            }
            if (start == SEGMENTS - WINDOW) playlist.append("#EXT-X-ENDLIST\n")
            text(playlist.toString(), HLS_TYPE)
        }
    }

    /** The ID3 tag that gives a packed-audio segment its time, in units of 90 kHz. */
    private fun id3Timestamp(timestamp: Long): ByteArray {
        val owner = "com.apple.streaming.transportStreamTimestamp".toByteArray() + 0
        val frame = owner + ByteArray(8) { (timestamp shr (56 - 8 * it)).toByte() }
        return Buffer()
            .write("ID3".toByteArray())
            .write(byteArrayOf(4, 0, 0))
            .writeInt(10 + frame.size)
            .write("PRIV".toByteArray())
            .writeInt(frame.size)
            .writeShort(0)
            .write(frame)
            .readByteArray()
    }

    /**
     * Decoders' adapters as [RealRecorder] makes them, asynchronous, except that one with no input
     * buffer to give first lets its threads deliver what they hold, and asks again: an input buffer
     * the codec has made free is always given.
     */
    private fun inputBuffersAtOnce(context: Context, clock: Clock): MediaCodecAdapter.Factory {
        val idling = IdlingMediaCodecAdapterFactory(context, clock)
        return MediaCodecAdapter.Factory { configuration ->
            val codec = idling.createAdapter(configuration)
            object : MediaCodecAdapter by codec {
                override fun dequeueInputBufferIndex(): Int {
                    val index = codec.dequeueInputBufferIndex()
                    if (index != MediaCodec.INFO_TRY_AGAIN_LATER) return index
                    idling.idleQueueingAndCallbackThreads()
                    return codec.dequeueInputBufferIndex()
                }
            }
        }
    }

    private companion object {
        const val PATH = "/live.mp3"
        const val AAC_PATH = "/live.aac"
        const val MULTIVARIANT_PLAYLIST = "/hls/master.m3u8"
        const val LIVE_PLAYLIST = "/live/index.m3u8"
        const val PACKED_PLAYLIST = "/packed/index.m3u8"
        const val HLS_TYPE = "application/vnd.apple.mpegurl"

        /** How long after the renderer last gave the position Record and Stop are pressed. */
        const val PRESS_LATER_MS = 500L
        const val SEGMENTS = 12
        const val WINDOW = 6
        const val FRAMES_PER_SEGMENT = 43

        /**
         * Samples per frame over the sample rate: an MP3 frame at 44.1 kHz, an AAC frame, and one
         * at 48 kHz.
         */
        const val MP3_US = 1152.0 / 44_100 * 1_000_000
        const val AAC_US = 1024.0 / 44_100 * 1_000_000
        const val MONO_US = 1024.0 / 48_000 * 1_000_000

        /** A position 10 ms into frame [index], in whole milliseconds as the player gives them. */
        fun frameUs(frameUs: Double, index: Int): Long =
            ((index * frameUs).toLong() + 10_000) / 1000 * 1000

        fun repeatedFrames(frames: List<Mp3Frame>, times: Int): List<ByteArray> =
            List(times) { frames.map { it.bytes } }.flatten()

        @JvmName("joinAdts") fun List<AdtsFrame>.join(): ByteArray = map { it.bytes }.join()

        fun List<ByteArray>.join(): ByteArray =
            Buffer().apply { forEach { write(it) } }.readByteArray()
    }
}
