package com.celsoazevedo.radiohz.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.NoEscapes
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/quality.md, untrusted data, and docs/playback.md, live behaviour: whatever a station's
 * server sends, the player neither fails nor hangs. A stream with no audio in it is a failed
 * connection, tried again until Keep trying for gives the error; one that plays and then breaks
 * plays, and is tried again once it has failed or ended. Its song information is read as text from
 * the network. Every case runs through the real player, Media3's own readers and the app's sources,
 * from a local server; Robolectric's decoders decode nothing, so what a phone's decoders make of
 * broken audio is for the emulator (`HostileStreamsDeviceTest`).
 */
@RunWith(AndroidJUnit4::class)
class HostileStreamsTest {
    @get:Rule(order = 0) val escapes = NoEscapes()

    @get:Rule(order = 1)
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val station = rig.station(PATH)
    private val mp3 = fixture("mp3-44k.mp3")

    @After fun tearDown() = rig.close()

    @Test fun noiseAsMp3() = assertNeverPlays(audio(noise(64 * 1024), "audio/mpeg"))

    @Test
    fun noiseWithoutAContentType() =
        assertNeverPlays(MockResponse.Builder().body(Buffer().write(noise(64 * 1024))).build())

    @Test fun noiseAsAnotherType() = assertNeverPlays(audio(noise(64 * 1024), "text/plain"))

    @Test fun aWebPageAsMp3() = assertNeverPlays(audio(webPage, "audio/mpeg"))

    @Test fun nothingWithOk() = assertNeverPlays(audio(ByteArray(0), "audio/mpeg"))

    @Test fun noContent() = assertNeverPlays(MockResponse.Builder().code(204).build())

    @Test
    fun notFoundWithABody() =
        assertNeverPlays(
            MockResponse.Builder().code(404).body(Buffer().write(webPage)).build(),
        )

    @Test
    fun aServerErrorWithABody() =
        assertNeverPlays(MockResponse.Builder().code(500).body(Buffer().write(mp3)).build())

    /**
     * docs/data.md, caps and time-outs: an error's body is not read, however large. Media3 would
     * read it whole into memory, so a server that answered with an endless one would take the app's
     * memory.
     */
    @Test
    fun aHugeBodyOnAnErrorIsNotRead() {
        val errors = CopyOnWriteArrayList<PlaybackException>()
        rig.exo.addListener(
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    errors += error
                }
            },
        )
        val body = EndlessBody(ByteArray(64 * 1024), limit = 32L * 1024 * 1024)
        assertNeverPlays(
            MockResponse.Builder()
                .code(500)
                .body(body)
                .removeHeader("Content-Length")
                .onResponseEnd(SocketEffect.CloseSocket())
                .build(),
        )

        val error = errors.first().cause as InvalidResponseCodeException
        assertEquals(500, error.responseCode)
        assertEquals(0, error.responseBody.size)
    }

    // Broken audio: what Media3's readers find of it plays, and the end is a dropped connection.

    @Test fun aFewMp3FramesThenNoise() = assertPlaysThenTriesAgain(mp3 + noise(256 * 1024), "mp3")

    /** A frame cut short now and then: Media3's reader finds the next, and plays on. */
    @Test
    fun aFewTruncatedMp3Frames() =
        assertPlaysThenTriesAgain(truncatedMp3Frames(repeated(mp3, 2), every = 10), "mp3")

    /**
     * Every third frame cut short: Media3's reader never finds the four frames in a row it needs to
     * follow the stream, and fails it as malformed after searching 128 KB.
     */
    @Test
    fun manyTruncatedMp3Frames() =
        assertNeverPlays(audio(truncatedMp3Frames(repeated(mp3, 2), every = 3), "audio/mpeg"))

    @Test
    fun theSampleRateChangesMidStream() =
        assertPlaysThenTriesAgain(mp3 + fixture("mp3-22k.mp3") + mp3, "mp3")

    @Test
    fun theChannelsChangeMidStream() =
        assertPlaysThenTriesAgain(mp3 + mp3InChannelMode(mp3, mode = 3) + mp3, "mp3")

    @Test
    fun damagedAdtsHeaders() =
        assertPlaysThenTriesAgain(damagedAdtsHeaders(repeated(fixture("lc.aac"), 2)), "aac")

    @Test
    fun aacThatChangesRateAndChannels() =
        assertPlaysThenTriesAgain(fixture("lc.aac") + fixture("hev2.aac"), "aac")

    @Test fun oggWithBadCrcs() = assertPlaysThenTriesAgain(badOggCrcs(fixture("opus.ogg")), "ogg")

    @Test fun opusWithoutItsOpusHead() = assertNeverPlays(oggAnswer(withoutFirstPage(OPUS)))

    @Test
    fun opusWithItsHeadersRepeated() =
        assertPlaysThenTriesAgain(withHeadersRepeated(fixture("opus.ogg")), "ogg")

    @Test
    fun chainedOggOfMixedCodecs() =
        assertPlaysThenTriesAgain(
            fixture("opus.ogg") + fixture("vorbis.ogg") + fixture("flac.oga") + fixture("opus.ogg"),
            "ogg",
        )

    @Test fun damagedFlac() = assertPlaysThenTriesAgain(damagedFlac(fixture("flac.flac")), "flac")

    // Song information.

    @Test
    fun icyMetaintThatIsNoInterval() {
        for (metaint in listOf("0", "-16", "99999999999", "sixteen", "")) {
            serve(audio(mp3, "audio/mpeg", "icy-metaint" to metaint))
            player.playStation(station.id)
            rig.runUntilStatus(PlayerStatus.Playing)
            player.exit()
        }
    }

    /** The interval as large as a number allows: no block comes, and the audio plays. */
    @Test
    fun theLargestIcyMetaint() =
        assertPlaysThenTriesAgain(mp3, "mp3", "icy-metaint" to Int.MAX_VALUE.toString())

    /**
     * Blocks the stream does not send: its audio is read as blocks, so what is left is no stream
     * Media3 reads, and the blocks soon run past its end.
     */
    @Test
    fun anIcyMetaintWithoutBlocks() =
        assertNeverPlays(audio(repeated(mp3, 2), "audio/mpeg", "icy-metaint" to "64"))

    /**
     * A block whose length byte runs past the end of the stream: a stream cut short, which fails.
     * Robolectric's decoders play only a stream read to its end, so here it never plays.
     */
    @Test
    fun anIcyBlockPastTheEnd() {
        // The stream's last block is empty, its length byte last: it says 4,080 bytes instead.
        val whole = withIcy(mp3.copyOf(mp3.size / ICY_INTERVAL * ICY_INTERVAL), listOf("Tone"))
        val stream = whole.copyOf(whole.size - 1) + MAX_BLOCK + noise(10)
        assertNeverPlays(audio(stream, "audio/mpeg", "icy-metaint" to ICY_INTERVAL.toString()))
    }

    /**
     * Text that is not valid UTF-8, here a character cut short and one that never ends, is read as
     * ISO-8859-1, as MetadataDecodersTest shows block by block.
     */
    @Test
    fun icyTextThatIsNotUtf8() {
        val broken =
            "StreamTitle='Caf".toByteArray() +
                byteArrayOf(0xC3.toByte(), 0x28, 0xE2.toByte()) +
                "';".toByteArray()

        assertTheSongIs("CafÃ(â", withIcyBlocks(repeated(mp3, 2), listOf(broken)))
    }

    /** The largest block, all title: the song is capped (docs/data.md, caps and time-outs). */
    @Test
    fun anEnormousStreamTitle() {
        val title = "StreamTitle='${"A".repeat(4000)} - ${"B".repeat(60)}';".toByteArray()
        serve(icyAnswer(withIcyBlocks(repeated(mp3, 2), listOf(title))))

        player.playStation(station.id)
        rig.runUntil { player.state.value.song is SongState.Known }

        assertEquals(500, (player.state.value.song as SongState.Known).song.text.length)
    }

    /** Control characters and direction controls never reach the screens. */
    @Test
    fun controlAndDirectionCharactersInAStreamTitle() =
        assertTheSongIs(
            "Miles Davis - So What",
            withIcy(
                repeated(mp3, 2),
                listOf("\u0000Miles\u0007 Davis\u202E - \u2066So\u0008 What\u200B\u0085"),
            ),
        )

    /**
     * ID3 tags in the stream with frames that lie about their size, of an unknown version, and one
     * claiming more than the cap allows: Media3's readers skip what they cannot read, and a tag
     * past the cap fails the connection (MediaSourcesTest).
     */
    @Test
    fun malformedId3TagsInTheStream() {
        val lying = id3Tag(version = 3, frame("TIT2", declared = 0x7FFFFFF, body = "\u0000Tone"))
        val unknown = id3Tag(version = 9, frame("TIT2", declared = 5, body = "\u0000Tone"))
        val nested = id3Tag(version = 4, frame("TXXX", declared = 40, body = "ID3".repeat(13)))

        assertPlaysThenTriesAgain(lying + unknown + nested + mp3 + lying + mp3, "mp3")
    }

    // Transport.

    /**
     * The connection reset halfway through a stream of known length: a failed connection.
     * Robolectric's decoders play only a stream read to its end, so here it never plays.
     */
    @Test
    fun theConnectionIsResetMidStream() =
        assertNeverPlays(
            audio(repeated(mp3, 3), "audio/mpeg")
                .newBuilder()
                .onResponseBody(SocketEffect.CloseSocket())
                .build(),
        )

    /**
     * Broken chunked encoding: a stream of no stated length, so a live one, which the app opens
     * again underneath while the player waits, until Keep trying for gives the error.
     */
    @Test
    fun brokenChunkedEncoding() =
        assertNeverPlays(
            MockResponse.Builder()
                .addHeader("Content-Type", "audio/mpeg")
                .body(Buffer().writeUtf8("10\r\n").write(mp3.copyOf(16)).writeUtf8("\r\nzz\r\n"))
                .removeHeader("Content-Length")
                .addHeader("Transfer-Encoding", "chunked")
                .onResponseEnd(SocketEffect.CloseSocket())
                .build(),
            stopped = false,
        )

    /** One byte a second never fills the buffer: the error after Keep trying for. */
    @Test
    fun oneByteASecond() =
        assertNeverPlays(
            audio(mp3, "audio/mpeg").newBuilder().throttleBody(1, 1, TimeUnit.SECONDS).build(),
            stopped = false,
        )

    /**
     * A Content-Length longer than the body: the body ends early, which is a failed connection.
     * Robolectric's decoders play only a stream read to its end, so here it never plays.
     */
    @Test
    fun aContentLengthThatIsTooLong() =
        assertNeverPlays(
            audio(repeated(mp3, 2), "audio/mpeg")
                .newBuilder()
                .setHeader("Content-Length", "${mp3.size * 3}")
                .onResponseEnd(SocketEffect.CloseSocket())
                .build(),
        )

    /** A Content-Length shorter than the body: the stream ends there. */
    @Test
    fun aContentLengthThatIsTooShort() =
        assertPlaysThenTriesAgain(
            repeated(mp3, 3),
            "mp3",
            build = { setHeader("Content-Length", "${mp3.size * 2}") },
        )

    /** The player asks for no compression: a gzip bomb is bytes no reader knows, never unpacked. */
    @Test
    fun aGzipBomb() =
        assertNeverPlays(
            audio(gzipBomb(64 * 1024 * 1024), "audio/mpeg", "Content-Encoding" to "gzip"),
        )

    /** Headers past OkHttp's 256 KB are a failed connection. */
    @Test
    fun enormousHeaders() =
        assertNeverPlays(
            audio(mp3, "audio/mpeg")
                .newBuilder()
                .apply { repeat(300) { addHeader("X-Padding-$it", "x".repeat(1000)) } }
                .build(),
        )

    /**
     * Plays [answer], which gives no sound: the player tries again, and after Keep trying for shows
     * the error. With [stopped], the player has stopped Media3 after the first connection by then;
     * a stream that keeps its connection, as one sent a byte a second, or a live one opened again
     * underneath, has not.
     */
    private fun assertNeverPlays(answer: MockResponse, stopped: Boolean = true) {
        serve(answer)
        player.playStation(station.id)
        if (stopped) {
            rig.runUntilStopped(1)
        } else {
            rig.runUntil { rig.server.requests.isNotEmpty() }
        }
        assertEquals(PlayerStatus.Connecting, player.state.value.status)

        rig.passTime(GIVE_UP_AFTER_MS)

        assertEquals(PlayerStatus.Error, player.state.value.status)
    }

    /** Plays [stream] as [kind]: sound, then, as its connection fails or ends, a try again. */
    private fun assertPlaysThenTriesAgain(
        stream: ByteArray,
        kind: String,
        vararg headers: Pair<String, String>,
        build: MockResponse.Builder.() -> MockResponse.Builder = { this },
    ) {
        serve(audio(stream, "audio/$kind", *headers).newBuilder().run(build).build())
        player.playStation(station.id)

        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)

        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
    }

    private fun assertTheSongIs(song: String, stream: ByteArray) {
        serve(icyAnswer(stream))
        player.playStation(station.id)

        rig.runUntil { player.state.value.song is SongState.Known }

        assertEquals(song, (player.state.value.song as SongState.Known).song.text)
    }

    private fun serve(answer: MockResponse) = rig.server.answer(PATH, answer)

    private fun icyAnswer(stream: ByteArray) =
        audio(stream, "audio/mpeg", "icy-metaint" to ICY_INTERVAL.toString())

    private fun oggAnswer(stream: ByteArray) = audio(stream, "audio/ogg")

    private companion object {
        const val PATH = "/live"
        val OPUS = fixture("opus.ogg")

        /** The length byte of the largest ICY block. */
        const val MAX_BLOCK: Byte = -1
    }
}

/** An ID3 tag of [version] holding [frames], its size synchsafe as the standard has it. */
private fun id3Tag(version: Int, frames: ByteArray): ByteArray =
    byteArrayOf(0x49, 0x44, 0x33, version.toByte(), 0, 0) + synchsafe(frames.size) + frames

/** An ID3 frame [id] whose header declares [declared] bytes, holding [body] as it is. */
private fun frame(id: String, declared: Int, body: String): ByteArray =
    id.toByteArray() + synchsafe(declared) + byteArrayOf(0, 0) + body.toByteArray()

private fun synchsafe(value: Int) = ByteArray(4) { ((value shr (7 * (3 - it))) and 0x7F).toByte() }
