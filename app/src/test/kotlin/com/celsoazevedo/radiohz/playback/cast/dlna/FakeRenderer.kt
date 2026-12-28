package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.playback.cast.CastMedia
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.HttpUrl

internal val LOOPBACK: InetAddress = InetAddress.getByAddress("", byteArrayOf(127, 0, 0, 1))

/** This computer as the network shared with devices: nothing in a test leaves it. */
internal fun loopbackNetwork(reaches: (InetAddress) -> Boolean = { it.isLoopbackAddress }) =
    LocalNetwork(LOOPBACK, NetworkInterface.getByInetAddress(LOOPBACK), reaches)

/** Waits short enough for a test, and long enough for a busy computer. */
internal val quickTiming =
    DlnaTiming(
        soon = 20.milliseconds,
        playing = 30.milliseconds,
        seldom = 60.milliseconds,
        question = 2.seconds,
        order = 2.seconds,
        settle = List(4) { 20.milliseconds },
        quiet = 100.milliseconds,
        beginning = 5.seconds,
        stopped = 60.milliseconds,
        load = 5.seconds,
        played = 0.seconds,
        firstWait = 30.milliseconds,
        longestWait = 50.milliseconds,
        connect = 1.seconds,
        giveUp = 1.seconds,
        leave = 5.seconds,
    )

internal fun media(name: String) =
    CastMedia("http://radio.example/$name", "audio/mpeg", name, imageUrl = null)

/** A media renderer on this computer, with the misbehaviours the test asks for. */
internal class FakeRenderer(private val id: String = "uuid:1234") : AutoCloseable {
    private val server = MockWebServer()

    /** The orders it was given, with what they said; its questions are counted in [asked]. */
    val heard = CopyOnWriteArrayList<String>()
    val asked = ConcurrentHashMap<String, Int>()

    @Volatile var state = "NO_MEDIA_PRESENT"
    @Volatile var status = "OK"
    @Volatile var address = ""
    @Volatile var metadata = ""
    @Volatile var volume = 20

    /** Its connections break off with no answer. */
    @Volatile var down = false

    /** The actions at which it breaks off with no answer. */
    @Volatile var breaksAt = emptySet<String>()

    /** The actions it does, but answers only after a long time. */
    @Volatile var slow = emptySet<String>()

    /** The errors it refuses actions with: each once, in order, and then those of [never]. */
    val refusals = ConcurrentHashMap<String, List<Int>>()
    val never = ConcurrentHashMap<String, Int>()

    /** What it does when told to; to set an address, whether it takes the metadata. */
    @Volatile var takes: (metadata: String) -> Boolean = { true }
    @Volatile var onPlay: () -> Unit = { state = "PLAYING" }
    @Volatile var onPause: () -> Unit = { state = "PAUSED_PLAYBACK" }
    @Volatile var onAsked: () -> Unit = {}

    @Volatile var formats = "http-get:*:audio/mpeg:*"
    @Volatile var volumeRange = ""
    @Volatile var name = "Living room"
    @Volatile var description: () -> String = ::usualDescription

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = answer(request)
            }
        server.start(LOOPBACK, 0)
    }

    val location: HttpUrl
        get() = HttpUrl.Builder().scheme("http").host("127.0.0.1").port(server.port).build()

    val requests = CopyOnWriteArrayList<RecordedRequest>()

    private fun answer(request: RecordedRequest): MockResponse {
        requests += request
        if (down) return gone()
        return when (request.url.encodedPath) {
            "/" -> xml(description())
            "/volume.xml" ->
                xml(
                    "<scpd><serviceStateTable><stateVariable><name>Volume</name>$volumeRange" +
                        "</stateVariable></serviceStateTable></scpd>",
                )
            // A place that never answers.
            "/stall" -> MockResponse.Builder().headersDelay(1, TimeUnit.HOURS).build()
            else -> act(request)
        }
    }

    private fun gone() = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()

    private fun xml(text: String, code: Int = 200) =
        MockResponse.Builder()
            .code(code)
            // As wrong as some devices have it.
            .addHeader("Content-Type", "text/html")
            .body(text)
            .build()

    private fun act(request: RecordedRequest): MockResponse {
        val action = request.headers["SOAPACTION"].orEmpty().trim('"').substringAfter('#')
        val said = checkNotNull(parseDeviceXml(checkNotNull(request.body).toByteArray()))
        fun value(name: String) = said.find(name)?.text.orEmpty()
        val question = action.startsWith("Get")
        if (question) asked.merge(action, 1, Int::plus)
        if (action in breaksAt) return gone()
        val error = refusals[action]?.firstOrNull() ?: never[action]
        refusals.computeIfPresent(action) { _, errors -> errors.drop(1) }
        if (error != null) return refused(error)
        val answer =
            when (action) {
                "SetAVTransportURI" -> {
                    if (!takes(value("CurrentURIMetaData"))) return refused(714)
                    address = value("CurrentURI")
                    metadata = value("CurrentURIMetaData")
                    if (state == "NO_MEDIA_PRESENT") state = "STOPPED"
                    heard += "Set $address"
                    ""
                }
                "Play" -> "".also { onPlay() }
                "Pause" -> "".also { onPause() }
                "Stop" -> "".also { state = "STOPPED" }
                "GetTransportInfo" -> {
                    onAsked()
                    "<CurrentTransportState>$state</CurrentTransportState>" +
                        "<CurrentTransportStatus>$status</CurrentTransportStatus>"
                }
                "GetMediaInfo" -> "<CurrentURI>${xmlText(address)}</CurrentURI>"
                "GetProtocolInfo" -> "<Source></Source><Sink>$formats</Sink>"
                "GetVolume" -> "<CurrentVolume>$volume</CurrentVolume>"
                "SetVolume" -> {
                    volume = value("DesiredVolume").toInt()
                    "".also { heard += "Volume $volume" }
                }
                else -> return refused(401)
            }
        if (action in setOf("Play", "Pause", "Stop")) heard += action
        val response = envelope("<u:${action}Response>$answer</u:${action}Response>")
        return if (action in slow) {
            response.newBuilder().headersDelay(1, TimeUnit.HOURS).build()
        } else {
            response
        }
    }

    private fun refused(error: Int) =
        envelope(
            "<s:Fault><faultcode>s:Client</faultcode><detail><UPnPError>" +
                "<errorCode>$error</errorCode></UPnPError></detail></s:Fault>",
            code = 500,
        )

    // The prefix u is declared nowhere, a mark comes first, and rubbish follows.
    private fun envelope(body: String, code: Int = 200) =
        xml("\uFEFF<s:Envelope><s:Body>$body</s:Body></s:Envelope>\u0000\u0000", code)

    fun usualDescription(): String =
        "<?xml version=\"1.0\"?><root xmlns=\"urn:schemas-upnp-org:device-1-0\"><device>" +
            "<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>" +
            "<friendlyName>$name</friendlyName><manufacturer>Acme</manufacturer>" +
            "<modelName>TV 1</modelName><UDN>$id</UDN><serviceList>" +
            service("AVTransport", "") +
            service("RenderingControl", "<SCPDURL>/volume.xml</SCPDURL>") +
            service("ConnectionManager", "") +
            "</serviceList></device></root>"

    private fun service(name: String, more: String) =
        "<service><serviceType>urn:schemas-upnp-org:service:$name:1</serviceType>" +
            "<controlURL>control/$name</controlURL>$more</service>"

    override fun close() = server.close()
}

/**
 * Returns once what [count] counts has stopped: it stays as it is while [pace], which counts
 * something done over and over on this computer meanwhile, goes up by [PACE_STEPS]. So a busy
 * computer only makes it take longer, and what goes on counting never ends it.
 */
internal suspend fun untilStill(count: () -> Int, pace: () -> Int) =
    withTimeout(30.seconds) {
        do {
            val counted = count()
            val until = pace() + PACE_STEPS
            while (pace() < until) delay(5)
        } while (count() != counted)
    }

private const val PACE_STEPS = 10

/** Answers every search with [answers], from this computer, and counts the questions. */
internal class FakeSearchGroup(private val answers: () -> List<String>) : AutoCloseable {
    private val socket = DatagramSocket(0, LOOPBACK)
    val address
        get() = socket.localSocketAddress!!

    val questions = CopyOnWriteArrayList<String>()

    init {
        thread(name = "search group") {
            val packet = DatagramPacket(ByteArray(2_000), 2_000)
            try {
                while (true) {
                    packet.length = 2_000
                    socket.receive(packet)
                    questions += String(packet.data, 0, packet.length)
                    answers().forEach {
                        val bytes = it.toByteArray()
                        socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
                    }
                }
            } catch (_: SocketException) {
                // Closed: the test is over.
            }
        }
    }

    override fun close() = socket.close()
}

internal fun searchAnswer(
    location: Any,
    target: String = "urn:schemas-upnp-org:device:MediaRenderer:1",
) = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLocation: $location\r\nST: $target\r\n\r\n"
