package com.celsoazevedo.radiohz.playback

import android.Manifest
import android.app.Application
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Log
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.drm.DrmSessionEventListener
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.extractor.Id3Peeker
import androidx.media3.test.utils.FakeExtractorInput
import androidx.media3.test.utils.FakeSampleStream
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.lang.management.ManagementFactory
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.createTempFile
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWifiManager

/**
 * How the player reads: stations within their caps, for HLS and ID3, and MP4, which has none
 * (docs/data.md, caps and time-outs), ICY song information through the same sources, saved
 * recordings from the media store alone (docs/playback.md, network sources), Media3's logs
 * (docs/quality.md), and its wake locks and the pace of its playback loop (docs/playback.md, player
 * settings).
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class MediaSourcesTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val server = MockWebServer().apply { start() }
    private val sources =
        hlsDataSources(OkHttpDataSource.Factory(testHttpClientFactory().streamClient()))

    @After
    fun tearDown() {
        server.close()
        Log.setLogLevel(Log.LOG_LEVEL_ALL)
    }

    /** docs/data.md, caps and time-outs: an HLS playlist or key fails past its cap, while read. */
    @Test
    fun hlsPlaylistsAndKeysAreReadUpToTheirCap() {
        for (type in listOf(C.DATA_TYPE_MANIFEST, C.DATA_TYPE_DRM)) {
            assertEquals(MAX_HLS_PLAYLIST_BYTES, readAll(type, MAX_HLS_PLAYLIST_BYTES))
            assertThrows(TooLargeException::class.java) {
                readAll(type, MAX_HLS_PLAYLIST_BYTES + 1)
            }
        }
    }

    /** The audio of an HLS stream has no cap: a live stream never ends. */
    @Test
    fun hlsAudioHasNoCap() {
        assertEquals(
            MAX_HLS_PLAYLIST_BYTES + 1,
            readAll(C.DATA_TYPE_MEDIA, MAX_HLS_PLAYLIST_BYTES + 1),
        )
    }

    /** docs/quality.md, components and storage: no stream address reaches a log in a release. */
    @Test
    fun media3LogsNothingOutsideDebugBuilds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.applicationInfo.flags =
            app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()

        PlayerRig().close()

        assertEquals(Log.LOG_LEVEL_OFF, Log.getLogLevel())
    }

    @Test
    fun media3LogsInDebugBuilds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.applicationInfo.flags = app.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE

        PlayerRig().close()

        assertEquals(Log.LOG_LEVEL_ALL, Log.getLogLevel())
    }

    /**
     * docs/playback.md, player settings: the metadata renderer never asks Media3's playback loop to
     * run sooner, so the audio renderer sets its pace. Media3's default for a started renderer is
     * every 10 ms, for as long as a station with song information plays. The player is idle, so the
     * test drives its renderer itself.
     */
    @Test
    fun theMetadataRendererLeavesThePaceToTheAudioRenderer() {
        val rig = PlayerRig()
        try {
            val renderer =
                (0 until rig.exo.rendererCount).map(rig.exo::getRenderer).single {
                    it.trackType == C.TRACK_TYPE_METADATA
                }
            val icy = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_ICY).build()
            val stream =
                FakeSampleStream(
                    DefaultAllocator(/* trimOnReset= */ true, /* individualAllocationSize= */ 1024),
                    /* mediaSourceEventDispatcher= */ null,
                    DrmSessionManager.DRM_UNSUPPORTED,
                    DrmSessionEventListener.EventDispatcher(),
                    icy,
                    emptyList(),
                )
            renderer.enable(
                RendererConfiguration.DEFAULT,
                arrayOf(icy),
                stream,
                /* positionUs= */ 0,
                /* joining= */ false,
                /* mayRenderStartOfStream= */ true,
                /* startPositionUs= */ 0,
                /* offsetUs= */ 0,
                MediaPeriodId(Any()),
            )
            renderer.start()

            assertEquals(
                Renderer.DEFAULT_IDLE_DURATION_TO_PROGRESS_US,
                renderer.getDurationToProgressUs(/* positionUs= */ 0, /* elapsedRealtimeUs= */ 0),
            )

            renderer.stop()
            renderer.disable()
        } finally {
            rig.close()
        }
    }

    /**
     * docs/data.md, caps and time-outs: the ID3 tags at the start of a stream are read up to their
     * cap of 12 MB, judged by the sizes their headers declare, before the tags themselves arrive.
     */
    @Test
    fun id3TagsAtTheStartAreReadUpToTheirCap() {
        // 12 MB of 1,048,576 bytes, written out: the test holds the documented value.
        val cap = 12_582_912L
        val atTheCap = id3Header(cap - 10) + ByteArray(100)
        assertEquals(atTheCap.size.toLong(), readThroughId3Cap(atTheCap))

        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(id3Header(cap - 9) + ByteArray(100))
        }
    }

    /**
     * Media3 reads an ID3 size as four bytes of seven bits each without masking off the top bit of
     * each, so a size byte of 0x80 or more declares more than a synchsafe size can: here 0x80 in
     * the first, 268,435,456 bytes.
     */
    @Test
    fun anId3SizeIsReadAsMedia3ReadsIt() {
        val header = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0, 0, 0x80.toByte(), 0, 0, 0)

        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(header + mp3Frames())
        }
    }

    /**
     * The top bit of each of the three lower size bytes counts as well: Media3 reads `04 FE FE F7`
     * as 12,582,903 bytes, so the tag is one byte over the cap with its header, and the top bits of
     * those bytes alone give 2,097,152, 16,384 and 128 of it. Both counts take them: one tag after
     * another from the start, where a header of version 0 is not a tag to the MP3 reader, and the
     * MP3 reader's search, past bytes that end the chain.
     */
    @Test
    fun theTopBitOfEachLowerId3SizeByteCounts() {
        val size = byteArrayOf(0x04, 0xfe.toByte(), 0xfe.toByte(), 0xf7.toByte())
        assertEquals(12_582_903, ParsableByteArray(size).readSynchSafeInt())
        fun header(version: Int) = byteArrayOf(0x49, 0x44, 0x33, version.toByte(), 0, 0) + size

        assertThrows(
            "A tag one byte over the cap, by its lower size bytes' top bits, passed the chain",
            TooLargeException::class.java,
        ) {
            readThroughId3Cap(header(version = 0) + mp3Frames())
        }
        assertThrows(
            "A tag one byte over the cap, by its lower size bytes' top bits, passed the search",
            TooLargeException::class.java,
        ) {
            readThroughId3Cap(ByteArray(1_000) + header(version = 4) + mp3Frames())
        }
    }

    /**
     * Media3 allocates a tag as soon as it has its ten-byte header, so the read that would complete
     * the header fails, however the bytes arrive: here one at a time, and nine come before the
     * failure.
     */
    @Test
    fun anId3HeaderOverTheCapNeverReachesMedia3() {
        val returned = mutableListOf<Int>()

        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(HOSTILE_ID3 + mp3Frames(), chunk = 1, returned = returned)
        }
        assertEquals(9, returned.sum())
    }

    /**
     * Tags that follow one another count together, and right after a tag, as at the start, a header
     * of any version counts: Media3's ADTS reader skips them all alike.
     */
    @Test
    fun id3TagsOneAfterAnotherCountTogether() {
        val half = MAX_LEADING_ID3_BYTES / 2
        val first = id3Header(half - 10) + ByteArray((half - 10).toInt())
        val fits = first + id3Header(half - 10, version = 0) + ByteArray(100)

        assertEquals(fits.size.toLong(), readThroughId3Cap(fits))
        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(first + id3Header(half - 9, version = 0) + ByteArray(100))
        }
    }

    /**
     * Media3's MP3 reader looks for a tag of version 2 to 4 past other bytes, up to 128 KB, until
     * something that looks like an MP3 frame: such a tag counts. A header of another version there,
     * one after an MP3 frame and one further on are the stream's audio, and pass.
     */
    @Test
    fun anId3TagWithinTheMp3SearchCounts() {
        val junk = ByteArray(1_000)
        assertThrows(TooLargeException::class.java) { readThroughId3Cap(junk + HOSTILE_ID3) }

        val passing =
            listOf(
                junk + id3Header(MAX_LEADING_ID3_BYTES, version = 0),
                mp3Frames().copyOf(4) + HOSTILE_ID3,
                ByteArray(128 * 1024 + 1) + HOSTILE_ID3,
            )
        for (body in passing) assertEquals(body.size.toLong(), readThroughId3Cap(body))
    }

    /**
     * The MP3 reader's search for a tag looks at a header starting 131,072 bytes after the start or
     * after the last tag it found, and at none further on.
     */
    @Test
    fun theMp3SearchEndsWhereMedia3sDoes() {
        val tag = id3Header(1_000) + ByteArray(1_000)
        for (before in listOf(ByteArray(0), tag)) {
            assertThrows(TooLargeException::class.java) {
                readThroughId3Cap(before + ByteArray(131_072) + HOSTILE_ID3)
            }
            val past = before + ByteArray(131_073) + HOSTILE_ID3
            assertEquals(past.size.toLong(), readThroughId3Cap(past))
        }
    }

    /**
     * The boundary the cap keeps is Media3's own: its MP3 reader searches with
     * `Mp3Extractor.MAX_SEARCH_BYTES`, 128 KB, and finds a tag that starts that many bytes in, but
     * not one byte further.
     */
    @Test
    fun media3sMp3SearchEndsAt128Kb() {
        val title = "TIT2".toByteArray() + byteArrayOf(0, 0, 0, 3, 0, 0, 3) + "So".toByteArray()
        val tag = id3Header(title.size.toLong()) + title
        fun found(before: Int): Boolean {
            val input =
                FakeExtractorInput.Builder()
                    .setData(ByteArray(before) + tag + ByteArray(100))
                    .build()
            return Id3Peeker().peekId3Data(input, null, 128 * 1024) != null
        }

        assertTrue(found(131_072))
        assertFalse(found(131_073))
    }

    /**
     * Media3's MP3 reader skips a header of another version than 2 to 4 and goes on searching byte
     * by byte, inside what that header declares: a tag it finds there counts. The ADTS, AC-3 and
     * AC-4 readers skip the whole of what such a header declares and take the header right after it
     * as the next tag: that one counts too.
     */
    @Test
    fun anId3TagInsideATagOfAnotherVersionCounts() {
        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(id3Header(1_000, version = 5) + ByteArray(10) + HOSTILE_ID3)
        }
        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(id3Header(1_000, version = 5) + ByteArray(1_000) + HOSTILE_ID3)
        }
    }

    /**
     * The ID3 cap looks at every byte of its search, which ADTS does not end: its headers do not
     * look like MP3 frames, and the search goes on through 128 KB, in HLS through most of every
     * segment. So the look allocates nothing per byte. Here the frames are silent, so nothing in
     * them looks like an MP3 frame either, and a tag at the end of the search still counts.
     *
     * Once the loop is hot, Java's compiler removes an allocation that does not outlive it, and the
     * tests before this one in the class make it hot; a phone does not always do the same. So the
     * scan runs on a copy of the source's class that no code has run yet, and the bytes this thread
     * allocated are counted over the whole search, after a scan of 1 KB has loaded the classes it
     * uses: whatever the loop allocates is allocated.
     */
    @Test
    fun theId3SearchThroughAdtsAllocatesNothingPerByte() {
        val frame = fixture("lc.aac").copyOf(7) + ByteArray(249)
        val adts = repeated(frame, 640)
        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(adts.copyOf(128 * 1024 - 100) + HOSTILE_ID3)
        }
        val buffer = ByteArray(16 * 1024)
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val fresh =
            notYetRun(Id3CappedDataSource::class.java)
                .getConstructor(DataSource::class.java, Boolean::class.javaPrimitiveType)
        fun scan(bytes: ByteArray): Long {
            val source = fresh.newInstance(ByteArrayDataSource(bytes), false) as DataSource
            val before = threads.currentThreadAllocatedBytes
            source.open(DataSpec(Uri.EMPTY))
            while (source.read(buffer, 0, buffer.size) != C.RESULT_END_OF_INPUT) continue
            source.close()
            return threads.currentThreadAllocatedBytes - before
        }

        scan(adts.copyOf(1024))
        val allocated = scan(adts)

        assertTrue("$allocated bytes allocated in ${adts.size}", allocated < 16 * 1024)
    }

    /**
     * Media3 takes a station's ICY blocks out of the stream before it reads, so they are not
     * counted: the second tag here starts right after the first in the audio, though ICY blocks
     * fall within the first.
     */
    @Test
    fun icyBlocksAreLeftOutOfTheId3Count() {
        val first = id3Header(5_000) + ByteArray(5_000)
        val audio = first + id3Header(MAX_LEADING_ID3_BYTES, version = 0) + ByteArray(5_000)
        val stream = withIcy(audio, List(10) { "Song $it" })

        assertThrows(TooLargeException::class.java) {
            readThroughId3Cap(
                stream,
                icy = true,
                headers = listOf("icy-metaint" to "$ICY_INTERVAL"),
            )
        }
    }

    /**
     * docs/data.md, caps and time-outs: a stream that starts with an ID3 tag over its cap fails at
     * the cap, as a failed connection, and the player tries again.
     */
    @Test
    fun aStreamWithAnId3TagOverItsCapFails() {
        val rig = PlayerRig()
        try {
            val station = rig.station("/live.mp3")
            rig.server.answer("/live.mp3", audio(HOSTILE_ID3 + mp3Frames(), "audio/mpeg"))

            rig.player.playStation(station.id)
            rig.runUntilStopped()

            assertCausedBy<TooLargeException>(rig.exo.playerError)
            assertEquals(PlayerStatus.Connecting, rig.player.state.value.status)
        } finally {
            rig.close()
        }
    }

    @Test
    fun aStreamWithASmallId3TagPlays() {
        val rig = PlayerRig()
        try {
            val station = rig.station("/live.mp3")
            val tagged = id3Header(1_000) + ByteArray(1_000) + mp3Frames()
            rig.server.answer("/live.mp3", audio(tagged, "audio/mpeg"))

            rig.player.playStation(station.id)

            rig.runUntilStatus(PlayerStatus.Playing)
        } finally {
            rig.close()
        }
    }

    /**
     * docs/data.md, caps and time-outs: the ID3 cap stays under what Media3's buffer takes before a
     * stream's tracks are known, 200 blocks of 64 KB, which must hold the leading tags whole in
     * ADTS, with room for the audio and ICY blocks read with them.
     */
    @Test
    fun theId3CapLeavesRoomInMedia3sBuffer() {
        val room = 512L * 1024
        assertEquals(13_107_200, DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE)
        assertTrue(
            "The ID3 cap of $MAX_LEADING_ID3_BYTES bytes leaves less than $room bytes of " +
                "Media3's buffer of ${DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE} bytes",
            MAX_LEADING_ID3_BYTES + room <= DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE,
        )
    }

    /**
     * An ADTS stream whose leading tag is as large as the cap allows plays. The answer ends before
     * the loader's next check after the tag, 13 MB in, so the rig's Media3 loads it whole, as it
     * must to show Playing (docs/testing.md, the real player on the JVM).
     */
    @Test
    fun anAdtsStreamWithAnId3TagAtTheCapPlays() {
        val rig = PlayerRig()
        try {
            val station = rig.station("/live.aac")
            val body = MAX_LEADING_ID3_BYTES - 10
            val tagged = id3Header(body) + ByteArray(body.toInt()) + repeated(fixture("lc.aac"), 20)
            rig.server.answer("/live.aac", audio(tagged, "audio/aac"))

            rig.player.playStation(station.id)
            rig.runUntil {
                rig.exo.playerError != null || rig.player.state.value.status == PlayerStatus.Playing
            }

            assertEquals(
                "A tag at the cap failed the stream: ${rig.exo.playerError?.cause}",
                PlayerStatus.Playing,
                rig.player.state.value.status,
            )
        } finally {
            rig.close()
        }
    }

    /**
     * A leading tag in ADTS larger than Media3's buffer before the stream's tracks are known
     * (13,107,200 bytes), by more than one of its loader's 1 MB steps, fails as too large. Let
     * through, it stops the loader with nothing to play, and Media3 fails the player as stuck after
     * 4 seconds, for the next connection to download the tag again.
     */
    @Test
    fun anAdtsStreamWithAnId3TagMedia3sBufferCannotHoldFails() {
        val rig = PlayerRig()
        try {
            val station = rig.station("/live.aac")
            val body = 14L * 1024 * 1024 - 10
            val tagged = id3Header(body) + ByteArray(body.toInt()) + repeated(fixture("lc.aac"), 20)
            rig.server.answer("/live.aac", audio(tagged, "audio/aac"))

            rig.player.playStation(station.id)
            rig.runUntil { rig.exo.playerError != null }

            assertCausedBy<TooLargeException>(
                rig.exo.playerError,
                "A tag too large for Media3's buffer passed the cap",
            )
        } finally {
            rig.close()
        }
    }

    /**
     * docs/playback.md, song information: a station's ICY song information reaches the player
     * through the app's own sources. Media3 finds a station's ICY interval in the response's
     * headers, so the ID3 cap must pass them on. The song is in the first block, which Media3 gives
     * on before the stream has been read to its end, when the player shows Playing.
     */
    @Test
    fun icySongInformationReachesThePlayer() {
        val rig = PlayerRig()
        try {
            val station = rig.station("/live.aac")
            val live = withIcy(repeated(fixture("lc.aac"), 20), listOf("Miles Davis - So What"))
            rig.server.answer(
                "/live.aac",
                audio(live, "audio/aac", "icy-metaint" to "$ICY_INTERVAL"),
            )

            rig.player.playStation(station.id)
            rig.runUntilStatus(PlayerStatus.Playing)
            rig.runUntilMedia3HasHandledItsCommands()

            assertEquals(
                "No song information from the stream's ICY blocks",
                SongState.Known(Song("Miles Davis - So What", "Miles Davis", "So What")),
                rig.player.state.value.song,
            )
        } finally {
            rig.close()
        }
    }

    /**
     * docs/data.md, caps and time-outs: MP4 boxes have no cap. Media3 allocates a box it reads
     * whole by the size its header declares; one too large to allocate fails the load, which the
     * player treats as a failed connection, trying again, and the app goes on: another station
     * plays. The box declares 2,147,483,647 bytes, the most either of Media3's MP4 readers takes:
     * more than Java allows in one array, so the test's own memory is never asked for it.
     */
    @Test
    fun anMp4BoxTooLargeToAllocateFailsTheConnection() {
        val rig = PlayerRig()
        try {
            val hostile = rig.station("/live.mp4")
            val ftyp = byteArrayOf(0, 0, 0, 16) + "ftypisom".toByteArray() + ByteArray(4)
            val mvhd = byteArrayOf(0x7f, -1, -1, -1) + "mvhd".toByteArray() + ByteArray(1_000)
            rig.server.answer("/live.mp4", audio(ftyp + mvhd, "audio/mp4"))

            rig.player.playStation(hostile.id)
            rig.runUntilStopped()

            assertCausedBy<OutOfMemoryError>(rig.exo.playerError)
            assertEquals(PlayerStatus.Connecting, rig.player.state.value.status)

            val other = rig.station("/live.aac", id = "0a1b2c3d-0000-4000-8000-000000000002")
            rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 20)))
            rig.player.playStation(other.id)
            rig.runUntilStatus(PlayerStatus.Playing)
        } finally {
            rig.close()
        }
    }

    /** Media3 reads the ID3 tag at the start of each HLS segment, so the cap applies there too. */
    @Test
    fun anHlsSegmentWithAnId3TagOverItsCapFails() {
        val rig = PlayerRig()
        try {
            val station = rig.station("/hls/index.m3u8", hls = true)
            rig.server.answer(
                "/hls/index.m3u8",
                text(String(fixture("hls-packed/index.m3u8")), "application/vnd.apple.mpegurl"),
            )
            for (index in 0..3) {
                // The segment's own tag, with the size of HOSTILE_ID3.
                val segment = fixture("hls-packed/seg$index.aac")
                HOSTILE_ID3.copyInto(segment, destinationOffset = 6, startIndex = 6)
                rig.server.answer("/hls/seg$index.aac", audio(segment, "audio/aac"))
            }

            rig.player.playStation(station.id)
            rig.runUntil { rig.exo.playerError != null }

            assertCausedBy<TooLargeException>(rig.exo.playerError)
        } finally {
            rig.close()
        }
    }

    /**
     * docs/playback.md, network sources: the saved recordings' source itself refuses an address
     * outside the media store, though what is there plays from the media store. The player's own
     * check would refuse it first, so the test gives the item to Media3 directly.
     */
    @Test
    fun theSavedRecordingSourceOpensOnlyTheMediaStore() {
        val file = createTempFile("tone", ".mp3").toFile().apply { writeBytes(mp3Frames()) }
        val inMediaStore = "content://media/external/audio/media/1"
        val elsewhere = "content://com.example.files/tone.mp3"
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
        // At another authority, the same provider stands in for another app's.
        Robolectric.setupContentProvider(TestMediaStore::class.java, "com.example.files")
        TestMediaStore.files[inMediaStore] = file
        TestMediaStore.files[elsewhere] = file
        val rig = PlayerRig()
        try {
            rig.exo.setMediaItem(MediaItem.fromUri(inMediaStore))
            rig.exo.prepare()
            rig.exo.play()
            rig.runUntil { rig.exo.isPlaying || rig.exo.playerError != null }
            assertNull(rig.exo.playerError)
            rig.exo.stop()

            rig.exo.setMediaItem(MediaItem.fromUri(elsewhere))
            rig.exo.prepare()
            rig.runUntil { rig.exo.isPlaying || rig.exo.playerError != null }

            assertCausedBy<NotRecordingAddressException>(rig.exo.playerError)
        } finally {
            rig.close()
            TestMediaStore.files.clear()
            file.delete()
        }
    }

    /**
     * docs/playback.md, player settings: the network wake lock keeps Wi-Fi awake while a station
     * plays, as well as the processor.
     */
    @Test
    @Config(shadows = [WifiLocksKept::class])
    fun wiFiIsKeptAwakeWhilePlaying() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.WAKE_LOCK)
        val rig = PlayerRig()
        try {
            val station = rig.station("/live.aac")
            rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 20)))

            // Media3 asks for the lock before it reports what changed, on its playback thread.
            rig.player.playStation(station.id)
            rig.runUntilStatus(PlayerStatus.Playing)
            rig.runUntilMedia3HasHandledItsCommands()
            assertTrue(
                "No Wi-Fi lock held while playing, of ${WifiLocksKept.locks.size} made",
                WifiLocksKept.locks.singleOrNull()?.isHeld == true,
            )

            rig.player.pause()
            rig.runUntilStatus(PlayerStatus.Paused)
            rig.runUntilMedia3HasHandledItsCommands()
            assertFalse("The Wi-Fi lock held while paused", WifiLocksKept.locks.single().isHeld)
        } finally {
            rig.close()
            WifiLocksKept.locks.clear()
        }
    }

    /**
     * Reads everything [body] gives through the ID3 cap, served with [headers], [chunk] bytes at a
     * time, and returns the number of bytes read. The count of each read goes into [returned].
     */
    private fun readThroughId3Cap(
        body: ByteArray,
        icy: Boolean = false,
        headers: List<Pair<String, String>> = emptyList(),
        chunk: Int = 16 * 1024,
        returned: MutableList<Int> = mutableListOf(),
    ): Long {
        server.enqueue(
            MockResponse.Builder()
                .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
                .body(Buffer().write(body))
                .build(),
        )
        val network = OkHttpDataSource.Factory(testHttpClientFactory().streamClient())
        val source = Id3CappedDataSource(network.createDataSource(), icy)
        source.open(DataSpec(Uri.parse(server.url("/x").toString())))
        try {
            val buffer = ByteArray(chunk)
            while (true) {
                val read = source.read(buffer, 0, chunk)
                if (read == C.RESULT_END_OF_INPUT) return returned.sum().toLong()
                returned += read
            }
        } finally {
            source.close()
        }
    }

    /** Reads everything a source for [type] gives for a body of [size] bytes. */
    private fun readAll(type: Int, size: Long): Long {
        server.enqueue(
            MockResponse.Builder().body(okio.Buffer().write(ByteArray(size.toInt()))).build(),
        )
        val source: DataSource = sources.createDataSource(type)
        source.open(DataSpec(Uri.parse(server.url("/x").toString())))
        try {
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = source.read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) return total
                total += read
            }
        } finally {
            source.close()
        }
    }
}

/** An ID3 header declaring 268,435,455 bytes, the most its synchsafe size can say. */
private val HOSTILE_ID3 = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0, 0, 0x7f, 0x7f, 0x7f, 0x7f)

/** An ID3 header of [version] declaring a tag of [size] bytes after it. */
private fun id3Header(size: Long, version: Int = 4): ByteArray =
    byteArrayOf(0x49, 0x44, 0x33, version.toByte(), 0, 0) +
        (3 downTo 0).map { ((size shr (7 * it)) and 0x7f).toByte() }

/** A few seconds of MP3, starting with a frame. */
private fun mp3Frames(): ByteArray = repeated(fixture("mp3-44k.mp3"), 2)

/**
 * A copy of [type], loaded afresh from the same class file by a loader of its own, so that none of
 * its code has run and Java has compiled none of it. Every other class it uses is the test's own.
 */
private fun notYetRun(type: Class<*>): Class<*> {
    val parent = checkNotNull(type.classLoader)
    val bytes =
        checkNotNull(parent.getResourceAsStream(type.name.replace('.', '/') + ".class")).use {
            it.readBytes()
        }
    return object : ClassLoader(parent) {
            val copy: Class<*> = defineClass(type.name, bytes, 0, bytes.size)
        }
        .copy
}

/** Asserts that [error] or a cause behind it is a [T], and shows [fault] and them all if not. */
private inline fun <reified T : Throwable> assertCausedBy(error: Throwable?, fault: String = "") {
    val causes = generateSequence(error) { it.cause }.toList()
    assertTrue("$fault $causes".trim(), causes.any { it is T })
}

/**
 * Robolectric's Wi-Fi manager, keeping the Wi-Fi locks it makes so that a test can see whether they
 * are held. Its count of active locks cannot tell: it counts every release, even of a lock not
 * held, and Media3 releases its lock each time it need not be held, held or not.
 */
@Implements(WifiManager::class)
class WifiLocksKept : ShadowWifiManager() {
    @Implementation
    override fun createWifiLock(lockType: Int, tag: String?): WifiManager.WifiLock =
        super.createWifiLock(lockType, tag).also { locks += it }

    companion object {
        val locks = CopyOnWriteArrayList<WifiManager.WifiLock>()
    }
}
