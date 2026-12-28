package com.celsoazevedo.radiohz.playback.cast

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.ByteBuffer
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The relay's HTTP server, over the loopback with plain sockets: what it answers, to whom, and what
 * it does with connections that ask for too much, too slowly or not at all.
 */
@RunWith(AndroidJUnit4::class)
class RelayServerTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    private val stream = RelayStream()
    private val open = mutableListOf<AutoCloseable>()

    @After
    fun tearDown() {
        open.asReversed().forEach { it.close() }
        assertNoRelayThreadsLeft()
    }

    private fun server(
        limits: RelayServer.Limits = RelayServer.Limits(),
        admits: (InetAddress) -> Boolean = { true },
    ) = RelayServer(LOOPBACK, stream, limits, admits = admits).also { open += it }

    private fun client(server: RelayServer, receiveBufferBytes: Int? = null) =
        RelayClient(server.url, receiveBufferBytes).also { open += it }

    /** Adds pieces of a tenth of a second that say which they are, from [numbers]. */
    private fun add(numbers: IntRange) {
        for (number in numbers) stream.add(number(number), 100_000)
    }

    private fun RelayClient.numbers(count: Int) = numbers(read(4 * count))

    @Test
    fun theStreamAsADeviceAsksForIt() {
        val device = client(server())
        add(1..30)

        assertEquals(PLAIN, device.ask(headers = listOf("Host: phone", "Range: bytes=0-")))
        assertEquals((1..30).toList(), device.numbers(30))
        add(31..33)
        assertEquals(listOf(31, 32, 33), device.numbers(3))
    }

    /** The device is told what is sent, and DLNA's features whether it was converted. */
    @Test
    fun theAnswerNamesWhatIsSent() {
        stream.output = RelayOutput.Encoded(RecordingFormat.Flac, converted = false)
        val head = client(server()).ask("HEAD", headers = listOf("getcontentFeatures.dlna.org: 1"))
        assertTrue("$head", "Content-Type: audio/flac" in head)
        assertTrue("$head", head.any { "DLNA.ORG_CI=0" in it })
    }

    /**
     * Uncompressed audio is WAV for a Google Cast device, and L16 for a DLNA one, with its rate and
     * channels in its content type and DLNA's profile for it named.
     */
    @Test
    fun uncompressedAudioIsNamedForEachKindOfDevice() {
        stream.output = RelayOutput.Pcm(PcmForm.Wav, 48_000)
        val wav = client(server()).ask("HEAD", headers = listOf("getcontentFeatures.dlna.org: 1"))
        assertTrue("$wav", "Content-Type: audio/wav" in wav)
        assertTrue("$wav", wav.none { "DLNA.ORG_PN" in it })

        stream.output = RelayOutput.Pcm(PcmForm.L16, 44_100)
        val l16 = client(server()).ask("HEAD", headers = listOf("getcontentFeatures.dlna.org: 1"))
        assertTrue("$l16", "Content-Type: audio/L16;rate=44100;channels=2" in l16)
        assertTrue(
            "$l16",
            l16.any { it.startsWith("contentFeatures.dlna.org: DLNA.ORG_PN=LPCM;") },
        )
        assertTrue("$l16", l16.any { "DLNA.ORG_CI=1" in it })
    }

    @Test
    fun http10IsAnsweredAlike() {
        val device = client(server())
        assertEquals(PLAIN, device.ask(version = "HTTP/1.0"))
        add(1..30)
        assertEquals((1..30).toList(), device.numbers(30))
    }

    /** HEAD gives the head alone, and leaves what plays as it is. */
    @Test
    fun headGivesTheHeadAlone() {
        val server = server()
        add(1..30)
        val playing = client(server)
        playing.ask()
        repeat(MAX_PLAYING + 1) {
            val device = client(server)
            assertEquals(PLAIN, device.ask("HEAD"))
            assertTrue(device.ended())
        }
        assertEquals((1..30).toList(), playing.numbers(30))
        add(31..31)
        assertEquals(listOf(31), playing.numbers(1))
    }

    /** DLNA's headers are given to a renderer that asks for them, however it writes their names. */
    @Test
    fun dlnasHeadersWhereAskedFor() {
        val server = server()
        val features =
            "contentFeatures.dlna.org: DLNA.ORG_OP=00;DLNA.ORG_CI=1;" +
                "DLNA.ORG_FLAGS=01100000000000000000000000000000"
        val both = listOf("getContentFeatures.DLNA.org: 1", "TransferMode.dlna.org: Streaming")
        assertEquals(
            PLAIN.dropLast(1) + "transferMode.dlna.org: Streaming" + features + PLAIN.last(),
            client(server).ask("HEAD", headers = both),
        )
        assertEquals(
            PLAIN.dropLast(1) + features + PLAIN.last(),
            client(server).ask(headers = both.take(1)),
        )
    }

    /**
     * A television that asks with every header of its own gets the whole stream, from where any
     * other would, and first the same answer to HEAD, for which nothing plays.
     */
    @Test
    fun aTelevisionLooksWithHeadAndThenPlays() {
        val server = server()
        val headers =
            listOf(
                "getcontentFeatures.dlna.org: 1",
                "transferMode.dlna.org: Streaming",
                "Icy-MetaData: 1",
                "Range: bytes=0-",
            )
        val looking = client(server)
        val looked = looking.ask("HEAD", headers = headers)
        assertTrue(looking.ended())
        add(1..30)
        val playing = client(server)

        assertEquals(looked, playing.ask(headers = headers))
        assertEquals("HTTP/1.1 200 OK", looked.first())
        assertTrue("transferMode.dlna.org: Streaming" in looked)
        assertEquals((1..30).toList(), playing.numbers(30))

        // Nor is a range that starts later, as to go on after a loss, refused or taken at its word.
        val later = client(server)
        assertEquals(PLAIN, later.ask(headers = listOf("Range: bytes=5000-")))
        assertEquals((1..30).toList(), later.numbers(30))
    }

    /** The picture is served whole beside the stream, and takes no place from what plays. */
    @Test
    fun thePictureIsServedBesideTheStream() {
        val server = server()
        val jpeg = ByteArray(300_000) { it.toByte() }
        val url = server.picture(jpeg)
        add(1..30)
        val playing = client(server).also { it.ask() }
        val head =
            listOf(
                "HTTP/1.1 200 OK",
                "Content-Type: image/jpeg",
                "Content-Length: 300000",
                "Cache-Control: no-store",
                "Access-Control-Allow-Origin: *",
                "Connection: close",
            )
        repeat(MAX_PLAYING + 1) {
            val device = RelayClient(url).also { open += it }
            assertEquals(head, device.ask())
            assertArrayEquals(jpeg, device.read(jpeg.size))
            assertTrue(device.ended())
        }
        val looking = RelayClient(url).also { open += it }
        assertEquals(head, looking.ask("HEAD"))
        assertTrue(looking.ended())
        assertEquals((1..30).toList(), playing.numbers(30))
    }

    /** Each picture has a path of its own, that is not the stream's; the one before is gone. */
    @Test
    fun anotherPictureTakesThePlaceOfTheOneBefore() {
        val server = server()
        val before = server.picture(byteArrayOf(1))
        val now = server.picture(byteArrayOf(2))
        assertEquals(3, setOf(before, now, server.url).size)

        assertEquals("HTTP/1.1 404 Not Found", RelayClient(before).also { open += it }.ask()[0])
        val device = RelayClient(now).also { open += it }
        device.ask()
        assertArrayEquals(byteArrayOf(2), device.read(1))
    }

    /** Whatever is asked for but the stream gets the same answer, which tells nothing. */
    @Test
    fun anyOtherPathGetsTheSameAnswer() {
        val server = server()
        val path = URI(server.url).path
        val last = if (path.last() == '0') '1' else '0'
        val others =
            listOf(
                "GET / HTTP/1.1",
                "GET /favicon.ico HTTP/1.1",
                "GET ${path.dropLast(1)}$last HTTP/1.1",
                "GET ${path.dropLast(1)} HTTP/1.1",
                "GET ${path}0 HTTP/1.1",
                "GET $path/ HTTP/1.1",
                "GET $path?a=b HTTP/1.1",
                "HEAD / HTTP/1.1",
                "POST / HTTP/1.1",
                "GET",
                "",
                "\u0000\u0001\u0002",
            )
        for (other in others) {
            val stranger = client(server)
            stranger.send("$other\r\n\r\n")
            assertEquals(
                other,
                listOf("HTTP/1.1 404 Not Found", "Connection: close"),
                stranger.head(),
            )
            assertTrue(other, stranger.ended())
        }
    }

    @Test
    fun otherMethodsAreRefused() {
        val server = server()
        for (method in listOf("POST", "PUT", "DELETE", "OPTIONS", "get")) {
            val device = client(server)
            assertEquals(
                listOf(
                    "HTTP/1.1 405 Method Not Allowed",
                    "Allow: GET, HEAD",
                    "Connection: close",
                ),
                device.ask(method),
            )
            assertTrue(device.ended())
        }
    }

    /** Each start has a path of its own, which cannot be guessed. */
    @Test
    fun thePathIsARandomToken() {
        val paths = List(20) { URI(server().url).path }
        assertEquals(20, paths.toSet().size)
        for (path in paths) {
            assertEquals(33, path.length)
            assertTrue(path, path.drop(1).all { it in "0123456789abcdef" })
        }
    }

    /**
     * On a Chromebook the device is given ChromeOS's address, which passes connections on to the
     * address listened on: the stream's address names the one given, at the port listened on.
     */
    @Test
    fun theAddressGivenToTheDeviceMayBeAnother() {
        val given = InetAddress.getByName("192.168.1.23")
        val server =
            RelayServer(LOOPBACK, RelayStream(), given = given) { true }.also { open += it }
        val url = URI(server.url)
        assertEquals("192.168.1.23", url.host)
        Socket().use { it.connect(InetSocketAddress(LOOPBACK, url.port), 5_000) }
    }

    /** Only the address given is listened on: a socket on every address answers on ::1 too. */
    @Test
    fun onlyTheAddressGivenIsListenedOn() {
        val url = URI(server().url)
        assertEquals("127.0.0.1", url.host)
        Socket().use { socket ->
            assertThrows(IOException::class.java) {
                socket.connect(InetSocketAddress("::1", url.port), 5_000)
            }
        }
    }

    /** A connection from another network is closed before it is read, without a byte. */
    @Test
    fun strangersFromOtherNetworksAreClosed() {
        val asked = mutableListOf<InetAddress>()
        val server = server {
            asked += it
            false
        }
        val stranger = client(server)
        assertTrue(stranger.ended())
        assertEquals(listOf(LOOPBACK), asked)
    }

    @Test
    fun aRequestThatIsTooLongIsClosed() {
        val device = client(server())
        device.send("GET ${device.path} HTTP/1.1\r\nCookie: ")
        device.send("a".repeat(MAX_REQUEST_BYTES))
        assertTrue(device.ended())
    }

    /** The time is for the whole request: sending a byte now and then does not win more. */
    @Test
    fun aRequestThatTakesTooLongIsClosed() {
        val device = client(server(RelayServer.Limits(request = 300.milliseconds)))
        device.send("GET ${device.path} HTTP/1.1\r\nCookie: ")
        waitUntil("the slow request is closed") {
            try {
                device.send("a")
                device.hasEnded()
            } catch (_: IOException) {
                true
            }
        }
    }

    /** Connections that ask for nothing hold no place that a device needs. */
    @Test
    fun aDeviceIsAnsweredThoughOthersHoldEveryPlace() {
        val server = server(RelayServer.Limits(request = 1.hours))
        val idle = List(3 * MAX_ASKING) { client(server) }
        // The oldest are closed for the newest.
        idle.dropLast(MAX_ASKING).forEach { assertTrue(it.ended()) }

        val device = client(server)
        assertEquals(PLAIN, device.ask())
        add(1..30)
        assertEquals((1..30).toList(), device.numbers(30))
        assertTrue(idle[2 * MAX_ASKING].ended())
        idle.takeLast(MAX_ASKING - 1).forEach { assertFalse(it.hasEnded()) }
    }

    /** A renderer opens one connection to look and one to play; a third ends the oldest. */
    @Test
    fun twoConnectionsPlayAndAThirdEndsTheOldest() {
        val server = server()
        add(1..30)
        val first = client(server).also { it.ask() }
        val second = client(server).also { it.ask() }
        assertEquals((1..30).toList(), first.numbers(30))
        assertEquals((1..30).toList(), second.numbers(30))
        add(31..31)
        assertEquals(listOf(31), first.numbers(1))
        assertEquals(listOf(31), second.numbers(1))

        val third = client(server).also { it.ask() }

        assertTrue(first.ended())
        assertEquals((1..31).toList(), third.numbers(31))
        assertEquals(
            listOf("1 connection", "2 connections", "2 connections"),
            log.lines("relay: playing to ").map { it.removePrefix("relay: playing to ") },
        )
        add(32..32)
        assertEquals(listOf(32), second.numbers(1))
        assertEquals(listOf(32), third.numbers(1))
    }

    /**
     * Poor Wi-Fi: a device alone that reads nothing for most of a minute, far longer than the
     * network stack holds sound for it, reads on where it stalled, with nothing lost or twice.
     */
    @Test
    fun aDeviceThatStallsReadsOnWhereItWas() {
        // As at 192 kbit/s, in tenths of a second.
        val size = 2_400
        fun addPieces(numbers: IntRange) {
            for (n in numbers) {
                stream.add(ByteBuffer.allocate(size).putInt(n).array(), 100_000)
            }
        }
        val device =
            client(
                server(RelayServer.Limits(stalled = 1.milliseconds)),
                receiveBufferBytes = 8 * 1024,
            )
        addPieces(1..30)
        device.ask()
        addPieces(31..600)
        // Back for a moment, and gone again.
        val before = List(100) { ByteBuffer.wrap(device.read(size)).getInt() }
        addPieces(601..650)
        val after = List(550) { ByteBuffer.wrap(device.read(size)).getInt() }

        assertEquals((1..650).toList(), before + after)
    }

    /** A connection the device lost, or stopped reading, ends once a newer one plays. */
    @Test
    fun anOlderConnectionThatStoppedReadingIsEnded() {
        val server = server(RelayServer.Limits(stalled = 50.milliseconds))
        val piece = ByteArray(16 * 1024)
        fun addPiece() = stream.add(piece, 1_000_000)
        repeat(3) { addPiece() }
        val first = client(server, receiveBufferBytes = 8 * 1024).also { it.ask() }
        val second = client(server).also { it.ask() }
        second.read(3 * piece.size)

        waitUntil("only the newer connection is left") {
            addPiece()
            second.read(piece.size)
            Thread.getAllStackTraces().keys.count { it.name == "$RELAY_THREADS-connection" } == 1
        }
        waitUntil("the first connection ends") { first.hasEnded() }
    }

    /** Closing ends what plays and what asks, and nothing listens any more. */
    @Test
    fun closingEndsEverything() {
        val server = server()
        val waiting = client(server).also { it.ask() }
        val asking = client(server)

        server.close()

        assertTrue(waiting.ended())
        assertTrue(asking.ended())
        assertThrows(ConnectException::class.java) { RelayClient(server.url) }
        assertNoRelayThreadsLeft()
    }

    private companion object {
        val LOOPBACK: InetAddress = InetAddress.getByName("127.0.0.1")

        val PLAIN =
            listOf(
                "HTTP/1.1 200 OK",
                "Content-Type: audio/aac",
                "Cache-Control: no-store",
                "Accept-Ranges: none",
                "Access-Control-Allow-Origin: *",
                "Connection: close",
            )
    }
}
