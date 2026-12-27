package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import com.celsoazevedo.radiohz.data.DebugLog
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

/** Casting with the app's own client of the Cast protocol, [CastV2Client], and no Google code. */
fun createCastOutput(context: Context, scope: CoroutineScope): CastOutput {
    val discovery = CastDiscovery(context)
    val sockets = CastSockets(context)
    return OwnCastOutput(
        scope,
        discovery.found,
        look = { if (it) discovery.start() else discovery.stop() },
        connect = sockets::open,
        log = DebugLog::add,
    )
}

/**
 * Chooses among the devices [found] by service name while [look] is on, and casts to one over the
 * connections [connect] opens.
 */
internal class OwnCastOutput(
    private val scope: CoroutineScope,
    private val found: StateFlow<Map<String, CastEndpoint>>,
    private val look: (Boolean) -> Unit,
    private val connect: suspend (CastEndpoint) -> CastConnection,
    private val timing: CastTiming = CastTiming(),
    private val log: (String) -> Unit = {},
) : CastOutput {
    private val mutableState = MutableStateFlow(CastState())
    override val state: StateFlow<CastState> = mutableState.asStateFlow()

    override val devices: StateFlow<List<CastDevice>> =
        found
            .map { found ->
                found.values.map { it.device }.distinctBy { it.id }.sortedBy { it.name }
            }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** A device chosen, with its own client and where it was last seen. */
    private inner class Chosen(@Volatile var endpoint: CastEndpoint) {
        val client = CastV2Client({ connect(endpoint) }, timing, log)
        lateinit var work: Job
        var shown: Job? = null
    }

    private var chosen: Chosen? = null

    /** Devices left, whose clients may still be closing the player there. */
    private val leaving = mutableListOf<Chosen>()

    private var searching = false

    init {
        // A device found again may have another address.
        scope.launch {
            found.collect { found ->
                for (one in leaving + listOfNotNull(chosen)) {
                    found.values
                        .find { it.device.id == one.endpoint.device.id }
                        ?.let { one.endpoint = it }
                }
                chosen?.let { now ->
                    mutableState.update { it.copy(address = now.endpoint.address) }
                }
            }
        }
    }

    override fun search(on: Boolean) {
        searching = on
        lookIfNeeded()
    }

    /** Looks for devices for the user, and for the one chosen, which may come back elsewhere. */
    private fun lookIfNeeded() =
        look(searching || state.value.run { device != null && link == CastLink.Reconnecting })

    override fun choose(device: CastDevice) {
        val endpoint = found.value.values.find { it.device.id == device.id } ?: return
        if (state.value.device?.id == device.id) return
        leaveQuietly()
        log("chosen ${device.name}")
        val next = Chosen(endpoint)
        chosen = next
        mutableState.value = CastState(device = device, address = endpoint.address)
        next.shown = scope.launch {
            next.client.state.collect { now ->
                mutableState.update {
                    it.copy(
                        link = now.link,
                        playback = now.playback,
                        volume = now.volume,
                        verified = now.verified,
                    )
                }
                lookIfNeeded()
            }
        }
        val before = leaving.filter { it.endpoint.device.id == device.id }
        next.work = scope.launch {
            // Closing the player of the last time would close this one too.
            before.forEach { it.work.cancelAndJoin() }
            val end =
                try {
                    next.client.run()
                } finally {
                    leaving -= next
                }
            log("ended: $end")
            // Left for another device, or for the phone: nothing of it shows any more.
            if (chosen !== next) return@launch
            next.shown?.cancel()
            ended(
                when (end) {
                    CastEnd.CouldNotConnect -> CastFailure.CouldNotConnect
                    CastEnd.ConnectionLost -> CastFailure.ConnectionLost
                    CastEnd.Left,
                    CastEnd.ClosedByDevice -> null
                },
            )
        }
    }

    private fun ended(failure: CastFailure?) {
        chosen = null
        mutableState.value = CastState(failure = failure)
        lookIfNeeded()
    }

    override fun leave() {
        if (state.value.device == null) return
        leaveQuietly()
        ended(null)
    }

    /**
     * Lets the client close the player on the device, in its own time, while this forgets it: what
     * the client does from now on is no longer shown.
     */
    private fun leaveQuietly() {
        val now = chosen ?: return
        chosen = null
        now.shown?.cancel()
        leaving += now
        now.client.leave()
    }

    override fun load(media: CastMedia) {
        chosen?.client?.load(media) ?: return
        mutableState.update { it.copy(playback = CastPlayback.Loading) }
    }

    override fun pause() {
        chosen?.client?.pause()
    }

    override fun stopMedia() {
        chosen?.client?.stopMedia() ?: return
        mutableState.update { it.copy(playback = CastPlayback.Idle) }
    }

    override fun setVolume(level: Float) {
        chosen?.client?.setVolume(level) ?: return
        mutableState.update { if (it.volume == null) it else it.copy(volume = level) }
    }
}
