package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.RoomRecordingIndex
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.playback.cast.CastSound
import com.celsoazevedo.radiohz.playback.cast.PhoneCastRelay
import com.celsoazevedo.radiohz.playback.cast.RelayOutput
import com.celsoazevedo.radiohz.playback.recording.Decoded
import com.celsoazevedo.radiohz.playback.recording.FixtureServer
import com.celsoazevedo.radiohz.playback.recording.MediaStoreRecorder
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import com.celsoazevedo.radiohz.playback.recording.PhoneRecordingPlaces
import com.celsoazevedo.radiohz.playback.recording.decode
import com.celsoazevedo.radiohz.playback.recording.onMain
import com.celsoazevedo.radiohz.playback.recording.recorderScope
import com.celsoazevedo.radiohz.playback.recording.stopAndJoin
import com.celsoazevedo.radiohz.playback.recording.waitFor
import com.celsoazevedo.radiohz.testing.LocalServer
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The relay with the phone's own codecs, in the player as it is built, its sound off: a local
 * stream played by it is read back over the loopback as a Cast device reads it, and Android's own
 * decoder plays what came, at the rate and with the channels expected, for as long as the stream.
 */
@RunWith(AndroidJUnit4::class)
class CastRelayDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val scope = recorderScope()
    private val relay = PhoneCastRelay(context)
    private val server = FixtureServer(times = 3)
    private val file = File(context.cacheDir, "relay.aac")
    private lateinit var exo: ExoPlayer

    init {
        val recorder =
            MediaStoreRecorder(
                context,
                PhoneRecordingPlaces(context),
                RoomRecordingIndex(database),
                {},
                scope,
            )
        val clients =
            HttpClientFactory(
                { "RadioHz/test" },
                Dns { listOf(LOOPBACK) },
                InetAddress::isLoopbackAddress,
            )
        onMain {
            exo =
                buildExoPlayer(
                    context,
                    recorder,
                    StreamConnections(clients.streamClient()),
                    StationLoadControl(),
                    relay,
                )
            exo.volume = 0f
        }
    }

    @After
    fun tearDown() {
        // On the main thread, as the player stops it: Android allows no network use there.
        onMain {
            relay.stop()
            exo.release()
        }
        scope.stopAndJoin()
        server.close()
        database.close()
        file.delete()
    }

    @Test
    fun mp3ArrivesWhole() = assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000), 44_100)

    /** HE-AAC names only its core, at half the rate, in ADTS: the device gets all of it. */
    @Test
    fun heAacArrivesAtItsFullRate() =
        assertStereo(relayed(server.url("/he.aac"), 6_548_000), 44_100)

    /** 24-bit FLAC, which Android's decoder gives as 24-bit samples on newer versions. */
    @Test
    fun flacOf24BitsArrivesWhole() =
        assertStereo(relayed(server.url("/flac-big.oga"), 6_000_000), 48_000)

    /** Mono at a low rate, for which the relay's bitrate is more than AAC allows. */
    @Test
    fun aLowRateInMonoIsConvertedToo() {
        val decoded = relayed(server.url("/mp3-22k.mp3"), 6_191_000)
        assertEquals(22_050 to 1, decoded.sampleRate to decoded.channels)
    }

    /**
     * The rate and channels change every second or so, within the connection, and the stream the
     * device gets keeps one format.
     */
    @Test
    fun changesOfFormatGoOnInOneStream() =
        assertStereo(relayed(server.url("/aac-change.aac"), 12_197_000), 44_100)

    /**
     * Read again on the phone, as after a reset, but not sent again: an HLS stream, in which Media3
     * can go back, of the fixture's first three segments, three times over.
     */
    @Test
    fun whatIsReadAgainIsNotSentAgain() {
        val segments =
            (0..2).joinToString("") { "#EXTINF:1,\n${server.url("/hls-ts/seg$it.ts")}\n" }
        val playlist =
            "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n" +
                List(3) { segments }.joinToString("#EXT-X-DISCONTINUITY\n") +
                "#EXT-X-ENDLIST\n"
        val answer =
            MockResponse.Builder()
                .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                .body(playlist)
                .build()
        LocalServer().use { playlists ->
            playlists.answer("/index.m3u8", answer)
            val decoded =
                relayed(playlists.url("/index.m3u8"), 9_056_000, hls = true) {
                    waitFor { onMain { exo.currentPosition } > 4_000 }
                    onMain { exo.seekTo(1_000) }
                }
            assertStereo(decoded, 44_100)
        }
    }

    /** The station's own audio, as Automatic sends it, in every format a stream of it can hold. */
    @Test
    fun theStationsOwnAudioArrivesWhole() {
        val original = CastSound(CastFormat.Automatic)
        assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000, sound = original), 44_100)
        assertStereo(relayed(server.url("/he.aac"), 6_548_000, sound = original), 44_100)
    }

    /** Opus and FLAC are streams with a header, which the device gets first. */
    @Test
    fun opusAndFlacArriveWhole() {
        val opus = CastSound(CastFormat.Opus)
        assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000, sound = opus), 48_000)
        val flac = CastSound(CastFormat.Flac)
        assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000, sound = flac), 44_100)
    }

    /** The phone's encoders take the highest bitrates offered for casting. */
    @Test
    fun theHighestBitratesArriveWhole() {
        val aac = CastSound(CastFormat.Aac, aacKbps = 320)
        assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000, sound = aac), 44_100)
        val opus = CastSound(CastFormat.Opus, opusKbps = 256)
        assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000, sound = opus), 48_000)
    }

    /**
     * Where AAC is refused, the station goes uncompressed: WAV, which Android's own extractor reads
     * though its sizes say nothing, and L16, big-endian with no header, so many bytes a second.
     */
    @Test
    fun uncompressedAudioArrivesWhole() {
        val noAac = setOf(RelayOutput.Safe)
        assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000, refused = noAac), 44_100)
        val l16 =
            relayed(
                server.url("/mp3-44k.mp3"),
                6_112_000,
                refused = noAac,
                pcm = PcmForm.L16,
                // 16-bit stereo at 44.1 kHz, as its content type says.
                decoded = {
                    val bytes = it.length()
                    Decoded(0, 44_100, bytes / 4 * 1_000_000 / 44_100, 44_100, 2, bytes)
                },
            )
        assertStereo(l16, 44_100)
    }

    /** A device that joins late begins with the newest 10 seconds, whatever the format. */
    @Test
    fun aDeviceThatJoinsLateGetsTheNewestSound() {
        FixtureServer(times = 10).use { long ->
            for (format in CastFormat.entries) {
                relayed(
                    long.url("/mp3-44k.mp3"),
                    10_000_000,
                    sound = CastSound(format),
                    late = true,
                )
            }
        }
    }

    /**
     * Finished at the end, as a saved recording is: the device gets the last frames too, those the
     * codecs held included, and then the end of the stream, with no stop.
     */
    @Test
    fun aFinishedStreamEndsAfterItsLastFrames() =
        assertStereo(relayed(server.url("/mp3-44k.mp3"), 6_112_000, finished = true), 44_100)

    private fun assertStereo(decoded: Decoded, rate: Int) =
        assertEquals(rate to 2, decoded.sampleRate to decoded.channels)

    /**
     * Plays the stream at [address] to its end, doing [meanwhile], and returns what Android's
     * decoder, or [decoded], makes of what the relay sent, once checked to last [expectedUs]. With
     * [finished], the relay is finished at the end, and the stream must end by itself.
     */
    private fun relayed(
        address: String,
        expectedUs: Long,
        hls: Boolean = false,
        sound: CastSound = CastSound(CastFormat.Aac),
        late: Boolean = false,
        refused: Set<RelayOutput> = emptySet(),
        pcm: PcmForm = PcmForm.Wav,
        decoded: (File) -> Decoded = { decode(context, it.toUri()) },
        finished: Boolean = false,
        meanwhile: () -> Unit = {},
    ): Decoded {
        val url = checkNotNull(runBlocking { relay.start(LOOPBACK, sound, refused, pcm) })
        val received = AtomicLong()
        var device = if (late) null else thread { receive(url, received) }
        onMain {
            exo.setMediaItem(StreamAddress(address.toHttpUrl(), hls).mediaItem())
            exo.prepare()
            exo.play()
        }
        meanwhile()
        waitFor(timeoutMs = 60_000) { onMain { exo.playbackState } == Player.STATE_ENDED }
        if (device == null) {
            // All of it has been converted.
            Thread.sleep(2_000)
            device = thread { receive(url, received) }
        }
        if (finished) {
            onMain { relay.finish() }
            device.join(30_000)
            assertFalse("The stream did not end by itself", device.isAlive)
        } else {
            // The conversion runs four times a second: once two in a row bring nothing, it is done.
            var before = -1L
            waitFor {
                val now = received.get()
                Thread.sleep(600)
                (now > 0 && now == before).also { before = now }
            }
        }
        onMain { relay.stop() }
        device.join()

        val decoded = decoded(file)
        Log.i(
            TAG,
            "$address: decoded ${decoded.durationUs} us of $expectedUs us, ${decoded.sampleRate} Hz, " +
                "${decoded.channels} channels, ${file.length()} bytes",
        )
        // Less the few frames the codecs still hold, as the station's stream does not end there;
        // more by the encoder's own delay.
        assertTrue(
            "Decoded ${decoded.durationUs} us of $expectedUs us",
            decoded.durationUs in expectedUs - 700_000..expectedUs + 150_000,
        )
        return decoded
    }

    /** Asks for the stream at [url] as a Cast device does, and keeps it in [file] to its end. */
    private fun receive(url: String, received: AtomicLong) {
        val address = URI(url)
        Socket(address.host, address.port).use { socket ->
            socket
                .getOutputStream()
                .write("GET ${address.path} HTTP/1.1\r\nRange: bytes=0-\r\n\r\n".toByteArray())
            val input = socket.getInputStream()
            check(input.head().startsWith("HTTP/1.1 200 OK\r\n"))
            file.outputStream().use { output ->
                val buffer = ByteArray(8_192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    received.addAndGet(read.toLong())
                }
            }
        }
    }

    private fun InputStream.head(): String {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(read().also { check(it >= 0) }.toChar())
        return head.toString()
    }

    private companion object {
        val LOOPBACK: InetAddress = InetAddress.getByName("127.0.0.1")
        const val TAG = "CastRelayDeviceTest"
    }
}
