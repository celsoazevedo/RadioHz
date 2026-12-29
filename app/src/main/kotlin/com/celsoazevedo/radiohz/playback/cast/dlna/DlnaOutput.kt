package com.celsoazevedo.radiohz.playback.cast.dlna

import android.content.Context
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.playback.cast.CastFailure
import com.celsoazevedo.radiohz.playback.cast.CastMedia
import com.celsoazevedo.radiohz.playback.cast.CastOutput
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.playback.cast.dlnaLog
import com.celsoazevedo.radiohz.playback.cast.forLog
import java.io.IOException
import java.net.SocketAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Playing on UPnP media renderers, as DLNA televisions, receivers and speakers are: the app finds
 * them ([DlnaDiscovery]) and gives them orders ([RendererClient]), and each fetches the station
 * itself.
 *
 * Neither UPnP nor DLNA has encryption or a login, so this cannot be made secret or sure: someone
 * on the same network can see which station plays, pretend to be a renderer, or play something else
 * on one. What the app does is to give them little and believe them little ([LocalClient],
 * [parseDeviceXml], [onDevice]), and to listen on nothing but the search's own socket, while it is
 * on.
 *
 * @param networks the networks shared with devices, looked up afresh each time: the phone's address
 *   changes.
 */
internal class DlnaOutput(
    private val networks: () -> List<LocalNetwork>,
    private val scope: CoroutineScope,
    private val timing: DlnaTiming = DlnaTiming(),
    search: SearchTiming = SearchTiming(),
    group: SocketAddress = SSDP_GROUP,
) : CastOutput {
    constructor(context: Context, scope: CoroutineScope) : this({ localNetworks(context) }, scope)

    private val discovery = DlnaDiscovery(networks, scope, search, group)
    private val mutableState = MutableStateFlow(CastState())
    override val state: StateFlow<CastState> = mutableState.asStateFlow()

    override val devices: StateFlow<List<CastDevice>> =
        discovery.found
            .map { found -> found.values.map { it.renderer.device } }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The device chosen, with its own client. */
    private inner class Casting(val place: RendererPlace) {
        val client = RendererClient({ reach(place) }, place.renderer.sonos, timing)
    }

    private var casting: Casting? = null

    /** The work with each device, by its ID: one left may still be told to stop. */
    private val work = mutableMapOf<String, Job>()

    override fun search(on: Boolean) = if (on) discovery.start() else discovery.stop()

    override fun choose(device: CastDevice) {
        val place = discovery.found.value[device.id] ?: return
        if (state.value.device?.id == device.id) return
        casting?.client?.leave()
        dlnaLog("chosen ${device.forLog()}")
        val next = Casting(place)
        casting = next
        mutableState.value = CastState(device = device, address = place.address)
        val before = work[device.id]
        work[device.id] = scope.launch {
            // The device may still have to be told to stop, from when it was left. That comes
            // first, and never after: it would stop the new stream.
            withTimeoutOrNull(timing.question) { before?.join() }
            before?.cancelAndJoin()
            val shown = launch { next.client.state.collect { show(next) } }
            val end = next.client.run()
            shown.cancel()
            dlnaLog("ended: $end")
            if (casting === next) ended(end)
        }
    }

    /** What the client of [from] shows, unless its device was left. */
    private fun show(from: Casting) {
        if (casting !== from) return
        val now = from.client.state.value
        mutableState.update {
            it.copy(
                link = now.link,
                playback = now.playback,
                volume = now.volume,
                listsPcmNotAac = now.listsPcmNotAac,
            )
        }
    }

    private fun ended(end: DlnaEnd) {
        casting = null
        mutableState.value =
            CastState(
                failure =
                    when (end) {
                        DlnaEnd.CouldNotConnect -> CastFailure.CouldNotConnect
                        DlnaEnd.ConnectionLost -> CastFailure.ConnectionLost
                        DlnaEnd.Left,
                        DlnaEnd.TakenOver -> null
                    },
            )
    }

    override fun leave() {
        val leaving = casting ?: return
        leaving.client.leave()
        ended(DlnaEnd.Left)
    }

    override fun load(media: CastMedia) = command { load(media) }

    override fun pause() = command { pause() }

    override fun stopMedia() = command { stopMedia() }

    override fun setVolume(level: Float) = command { setVolume(level) }

    private fun command(give: RendererClient.() -> Unit) {
        val now = casting ?: return
        now.client.give()
        show(now)
    }

    /**
     * Finds the device at [place] again and reads its description afresh: where it takes orders may
     * have changed, and by now another device may have its address.
     */
    private suspend fun reach(place: RendererPlace): RendererControl {
        val network =
            networks().find { it.reaches(place.address) }
                ?: throw IOException("Not on the device's network")
        val client = LocalClient(network)
        val renderer = client.renderer(place.location, place.address, timing.question)
        if (renderer.device.id != place.renderer.device.id) {
            throw IOException("Another device has the address")
        }
        return RendererControl(client, renderer, timing.question, timing.order)
    }
}
