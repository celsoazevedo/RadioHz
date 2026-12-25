package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.playback.cast.CastLog
import java.io.IOException
import java.net.InetAddress
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl
import okhttp3.Request

/** A renderer found: where it is, and where it describes itself. */
internal class RendererPlace(
    val renderer: Renderer,
    val location: HttpUrl,
    val address: InetAddress,
)

/** When a search asks; tests shorten it. */
internal class SearchTiming(
    /** The first questions, soon after one another, since datagrams get lost. */
    val first: List<Duration> = listOf(0.seconds, 0.5.seconds, 1.5.seconds, 4.seconds),
    /** Then one question in each of these. */
    val round: Duration = 15.seconds,
    val description: Duration = 5.seconds,
)

/**
 * Looks for media renderers on the [networks] the phone shares with them, while [start]ed: it asks
 * all devices who is one ([askForRenderers]) and reads each answer's description once. Nothing is
 * open while it is stopped.
 *
 * Anyone on the network can answer, for as many devices as they like, so a search reads at most
 * [MOST_PLACES] descriptions, [MOST_AT_ONE] of them at one address, which may stand for many
 * speakers. A device found keeps its place while the search goes on: another address that claims
 * the same ID later is not believed.
 */
internal class DlnaDiscovery(
    private val networks: () -> List<LocalNetwork>,
    private val scope: CoroutineScope,
    private val timing: SearchTiming = SearchTiming(),
    private val group: SocketAddress = SSDP_GROUP,
) {
    private val mutableFound = MutableStateFlow<Map<String, RendererPlace>>(emptyMap())

    /** What was found, by the device's lasting ID. */
    val found: StateFlow<Map<String, RendererPlace>> = mutableFound.asStateFlow()

    private var search: Job? = null

    fun start() {
        if (search != null) return
        mutableFound.value = emptyMap()
        search = scope.launch(Dispatchers.IO) { Search(this).run() }
    }

    fun stop() {
        search?.cancel()
        search = null
    }

    /** One search, whose reading goes on in [reads] while it asks again. */
    private inner class Search(private val reads: CoroutineScope) {
        /** How often each place was read. */
        private val read = ConcurrentHashMap<HttpUrl, Int>()

        /** So that no device, however slow, holds up the reading of another. */
        private val turns = ConcurrentHashMap<InetAddress, Semaphore>()

        /** The networks are looked up for each round: the Wi-Fi may come while the search is on. */
        suspend fun run() {
            var waits = timing.first
            while (true) {
                coroutineScope {
                    launch { delay(timing.round) }
                    networks().forEach { network -> launch { ask(network, waits) } }
                }
                waits = listOf(Duration.ZERO)
            }
        }

        private suspend fun ask(network: LocalNetwork, waits: List<Duration>) {
            val client = LocalClient(network)
            try {
                askForRenderers(network, waits, timing.round, group) { (location, address) ->
                    if (mayRead(location)) reads.launch { describe(client, location, address) }
                }
            } catch (e: IOException) {
                // As without Android 17's permission; the next round tries again.
                CastLog.add("DLNA: search failed: $e")
            }
        }

        /** Whether to read [location]: once, and again after a failure, a few times. */
        @Synchronized
        private fun mayRead(location: HttpUrl): Boolean {
            val times = read[location] ?: 0
            val new = times == 0
            if (times >= MOST_READS || new && read.size >= MOST_PLACES) return false
            if (new && read.keys.count { it.host == location.host } >= MOST_AT_ONE) return false
            read[location] = if (new) READING else times + READING
            return true
        }

        private suspend fun describe(client: LocalClient, location: HttpUrl, address: InetAddress) {
            val turn = turns.computeIfAbsent(address) { Semaphore(READS_AT_ONCE) }
            val renderer =
                try {
                    turn.withPermit { client.renderer(location, address, timing.description) }
                } catch (e: IOException) {
                    CastLog.add("DLNA: $location could not be read: $e")
                    // An answer after this one may try again.
                    read.computeIfPresent(location) { _, times -> times - READING + 1 }
                    return
                }
            val device = renderer.device
            CastLog.add("DLNA: device ${device.name} (${device.model}) at $location")
            mutableFound.update { it.with(RendererPlace(renderer, location, address)) }
        }
    }

    private companion object {
        const val MOST_PLACES = 64
        const val MOST_AT_ONE = 16

        /** Of one device. */
        const val READS_AT_ONCE = 2

        /** The tries at a description that cannot be read. */
        const val MOST_READS = 3

        /** Added to a place's tries while it is read, and left there once it was. */
        const val READING = 100
    }
}

/**
 * These places and [new], in place of the same device's earlier one, as when it started again on
 * another port, but only at the same address.
 */
internal fun Map<String, RendererPlace>.with(new: RendererPlace): Map<String, RendererPlace> {
    val id = new.renderer.device.id
    val before = this[id]
    return if (before != null && before.address != new.address) this else this + (id to new)
}

/** What the renderer at [address] says of itself at [location]. */
internal suspend fun LocalClient.renderer(
    location: HttpUrl,
    address: InetAddress,
    patience: Duration,
): Renderer {
    val answer = send(Request.Builder().url(location).build(), MAX_DESCRIPTION, patience)
    if (answer.code != 200) throw IOException("Status ${answer.code}")
    return parseRenderer(answer.body, location, address)
        ?: throw IOException("Not a renderer's description")
}

/** The longest description of a device, or of one of its services, that is read. */
internal const val MAX_DESCRIPTION = 256L * 1024
