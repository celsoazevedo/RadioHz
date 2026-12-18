package com.celsoazevedo.radiohz.playback.recording

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.test.utils.FakeMediaPeriod
import androidx.media3.test.utils.FakeMediaSource
import androidx.media3.test.utils.FakeSampleStream.FakeSampleStreamItem
import androidx.media3.test.utils.FakeTimeline
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * docs/playback.md, capture: the station's media source tells the recorder of each format and frame
 * of the audio track as the renderer reads it, and of each reset that will have it read again; not
 * of peeks, of frames read without their data, or of other tracks.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class CapturingMediaSourceTest {
    private val audio = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_MPEG).build()
    private val metadata = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_ICY).build()
    private val told = mutableListOf<String>()
    private val capture =
        object : Capture {
            override fun periodCreated(period: Any) {
                told += "created"
            }

            override fun periodReleased(period: Any) {
                told += "released"
            }

            override fun format(period: Any, format: Format) {
                told += "format ${format.sampleMimeType}"
            }

            override fun frame(period: Any, timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) {
                val bytes = ByteArray(to - from)
                buffer.duplicate().apply { position(from) }.get(bytes)
                told += "frame $timeUs ${bytes.toList()}"
            }

            override fun reset(period: Any, positionUs: Long) {
                told += "reset $positionUs"
            }

            override fun restart(period: Any) {
                told += "restart"
            }
        }

    /** Added to where the child lands when it seeks: below 0, it lands before the position. */
    private var seekOffsetUs = 0L

    private val source =
        CapturingMediaSource(
            object :
                WrappingMediaSource(
                    FakeMediaSource.Builder()
                        .setTimeline(FakeTimeline())
                        .setFormats(audio, metadata)
                        .setTrackDataFactory { format, _ -> trackData(format) }
                        .build(),
                ) {
                override fun createPeriod(
                    id: MediaSource.MediaPeriodId,
                    allocator: Allocator,
                    startPositionUs: Long,
                ): MediaPeriod =
                    (mediaSource.createPeriod(id, allocator, startPositionUs) as FakeMediaPeriod)
                        .also { it.setSeekToUsOffset(seekOffsetUs) }

                override fun releasePeriod(mediaPeriod: MediaPeriod) =
                    mediaSource.releasePeriod(mediaPeriod)
            },
            capture,
        )

    private fun trackData(format: Format): List<FakeSampleStreamItem> =
        if (format === audio) {
            listOf(
                FakeSampleStreamItem.sample(
                    0,
                    C.BUFFER_FLAG_KEY_FRAME,
                    byteArrayOf(1, 1),
                ),
                FakeSampleStreamItem.sample(
                    10,
                    C.BUFFER_FLAG_KEY_FRAME,
                    byteArrayOf(2),
                ),
                FakeSampleStreamItem.END_OF_STREAM_ITEM,
            )
        } else {
            listOf(
                FakeSampleStreamItem.sample(0, C.BUFFER_FLAG_KEY_FRAME, byteArrayOf(9)),
                FakeSampleStreamItem.END_OF_STREAM_ITEM,
            )
        }

    @Test
    fun theAudioTracksFormatsAndFramesAreToldAsTheyAreRead() {
        val period = preparedPeriod()
        val streams = select(period)
        val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
        // Codec configuration the renderer may write in front of the frame is not the frame's.
        buffer.ensureSpaceForWrite(4)
        checkNotNull(buffer.data).put(byteArrayOf(7, 7))

        read(streams[0], buffer)
        read(streams[0], buffer)
        read(streams[0], buffer, SampleStream.FLAG_PEEK)
        read(streams[0], buffer, SampleStream.FLAG_OMIT_SAMPLE_DATA)
        read(streams[1], buffer)
        read(streams[1], buffer)

        assertEquals(
            listOf("created", "reset 0", "format audio/mpeg", "frame 0 [1, 1]"),
            told,
        )
    }

    @Test
    fun aSeekIsAReset() {
        val period = preparedPeriod()
        select(period)
        told.clear()

        period.seekToUs(10)

        assertEquals(listOf("reset 10"), told)
    }

    /**
     * Frames read again: a child that lands before the position asked, as a station's stream that
     * cannot seek loads again from the start, restarts the times.
     */
    @Test
    fun aSeekThatLandsBeforeThePositionIsARestart() {
        seekOffsetUs = -10
        val period = preparedPeriod()
        select(period)
        told.clear()

        assertEquals(0L, period.seekToUs(10))

        assertEquals(listOf("restart"), told)
    }

    /** A new selection gives the audio a new stream, read again from the position: a reset. */
    @Test
    fun aNewSelectionIsAReset() {
        val period = preparedPeriod()
        val streams = select(period)
        told.clear()

        val again = select(period, retain = false, previous = streams, positionUs = 10)

        assertEquals(listOf("reset 10"), told)
        assertTrue(again[0] !== streams[0])
    }

    @Test
    fun releasingThePeriodIsTold() {
        val period = preparedPeriod()
        told.clear()

        source.releasePeriod(period)

        assertEquals(listOf("released"), told)
    }

    private fun preparedPeriod(): MediaPeriod {
        source.prepareSource({ _, _ -> }, PlayerId.UNSET, BandwidthMeter.NO_OP)
        shadowOf(Looper.getMainLooper()).idle()
        val timeline = FakeTimeline()
        val uid = timeline.getUidOfPeriod(0)
        val period =
            source.createPeriod(
                MediaSource.MediaPeriodId(uid),
                DefaultAllocator(true, 1024),
                0,
            )
        var prepared = false
        period.prepare(
            object : MediaPeriod.Callback {
                override fun onPrepared(mediaPeriod: MediaPeriod) {
                    prepared = true
                }

                override fun onContinueLoadingRequested(source: MediaPeriod) = Unit
            },
            0,
        )
        shadowOf(Looper.getMainLooper()).idle()
        check(prepared)
        return period
    }

    /** Selects both tracks, the audio first; with [retain] false, both get new streams. */
    private fun select(
        period: MediaPeriod,
        retain: Boolean = true,
        previous: Array<SampleStream?> = arrayOfNulls(2),
        positionUs: Long = 0,
    ): Array<SampleStream?> {
        val groups = period.trackGroups
        val selections: Array<ExoTrackSelection?> =
            arrayOf(FixedTrackSelection(groups[0], 0), FixedTrackSelection(groups[1], 0))
        val streams = previous.copyOf()
        period.selectTracks(
            selections,
            BooleanArray(2) { retain },
            streams,
            BooleanArray(2),
            positionUs,
        )
        period.continueLoading(LoadingInfo.Builder().setPlaybackPositionUs(positionUs).build())
        return streams
    }

    private fun read(stream: SampleStream?, buffer: DecoderInputBuffer, flags: Int = 0) {
        checkNotNull(stream).readData(FormatHolder(), buffer, flags)
    }
}
