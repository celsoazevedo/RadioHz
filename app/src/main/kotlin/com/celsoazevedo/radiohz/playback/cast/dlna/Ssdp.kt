package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.numericHost
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl

/** The renderers themselves, and the service to play on, which is all that some answer for. */
private val TARGETS =
    listOf(
        "urn:schemas-upnp-org:device:MediaRenderer:1",
        "urn:schemas-upnp-org:service:AVTransport:1",
    )

/** Where every UPnP device listens. */
internal val SSDP_GROUP: SocketAddress =
    InetSocketAddress(InetAddress.getByAddress(byteArrayOf(-17, -1, -1, -6)), 1900)

/** A question to all devices for [target], to answer within 2 seconds. */
internal fun ssdpQuestion(target: String): ByteArray =
    ("M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: $target\r\n\r\n")
        .toByteArray(Charsets.US_ASCII)

/** Where a renderer says it describes itself, and the address that names. */
internal data class SsdpPlace(val location: HttpUrl, val address: InetAddress)

/**
 * The place that [datagram], the answer of a renderer, names, or null when it is not one, or names
 * a place on no address that [reaches] allows. The address may be another than the one that
 * answered: a computer on two networks, or on cable and Wi-Fi at once, may answer from either.
 */
internal fun parseSsdpAnswer(
    datagram: ByteArray,
    reaches: (InetAddress) -> Boolean,
): SsdpPlace? {
    val lines = String(datagram, Charsets.ISO_8859_1).lineSequence().map { it.trim() }
    if (!ANSWER.containsMatchIn(lines.first())) return null
    val headers = lines.drop(1).takeWhile { it.isNotEmpty() }.take(MAX_HEADERS).toList()
    fun header(name: String) =
        headers
            .find { it.substringBefore(':').trim().equals(name, ignoreCase = true) }
            ?.substringAfter(':', "")
            ?.trim()
    // Some answer every question, for whatever they are.
    val target = header("ST")
    if (target != null && ":MediaRenderer:" !in target && ":AVTransport:" !in target) return null
    val location = header("LOCATION")
    val address = location?.let(::webAddressOrNull)?.let(::addressOf)?.takeIf(reaches)
    return address?.let { onDevice(location, base = null, it) }?.let { SsdpPlace(it, address) }
}

/** The address [url] is written with; null for a name, and for numbers written oddly. */
private fun addressOf(url: HttpUrl): InetAddress? =
    try {
        numericHost(url.host)
    } catch (_: AddressRefusedException) {
        null
    }

private val ANSWER = Regex("^HTTP/1\\.[01] +200\\b")
private const val MAX_HEADERS = 40

/**
 * Asks the devices on [network] which are renderers, once after each of [waits], and gives
 * [onAnswer] the place there that each answer from a device there names, until [length] has passed.
 * Blocks, and ends within [LOOK] of being cancelled.
 *
 * The socket is on the phone's address on that network, so nothing reaches it from another, and is
 * open only this long. Answers come to it alone, not to the group, so Android's Wi-Fi delivers them
 * without a multicast lock, which is for datagrams "not explicitly addressed to this device"
 * (WifiManager.MulticastLock).
 */
internal suspend fun askForRenderers(
    network: LocalNetwork,
    waits: List<Duration>,
    length: Duration,
    group: SocketAddress = SSDP_GROUP,
    onAnswer: (SsdpPlace) -> Unit,
) {
    MulticastSocket(InetSocketAddress(network.address, 0)).use { socket ->
        network.bind(socket)
        socket.networkInterface = network.networkInterface
        socket.timeToLive = HOPS
        val started = TimeSource.Monotonic.markNow()
        val due = ArrayDeque(waits)
        val packet = DatagramPacket(ByteArray(MAX_DATAGRAM), MAX_DATAGRAM)
        var second = -1L
        var heard = 0
        while (started.elapsedNow() < length) {
            currentCoroutineContext().ensureActive()
            while (due.isNotEmpty() && due.first() <= started.elapsedNow()) {
                due.removeFirst()
                TARGETS.map(::ssdpQuestion).forEach {
                    socket.send(DatagramPacket(it, it.size, group))
                }
            }
            socket.soTimeout = LOOK.inWholeMilliseconds.toInt()
            packet.length = MAX_DATAGRAM
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                continue
            }
            val now = started.elapsedNow().inWholeSeconds
            if (now != second) {
                second = now
                heard = 0
            }
            // One that fills the buffer was cut short, and no device's is so long.
            if (++heard > MOST_A_SECOND || packet.length == MAX_DATAGRAM) continue
            if (!network.reaches(packet.address)) continue
            parseSsdpAnswer(packet.data.copyOf(packet.length), network.reaches)?.let(onAnswer)
        }
    }
}

/** As far as UPnP's own rules let a question travel: this network, and one beside it. */
private const val HOPS = 2
private const val MAX_DATAGRAM = 4_096

/** More than a home full of devices answering both questions at once. */
private const val MOST_A_SECOND = 100

/** How long the search waits on its socket before it looks whether to ask again, or to end. */
private val LOOK = 0.2.seconds
