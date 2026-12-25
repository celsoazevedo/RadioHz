package com.celsoazevedo.radiohz.playback.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Several [outputs] as one, each with its own kind of device: one list of all their devices, and
 * the state of the one in use. Only one has a device at a time. The one that got a device last is
 * in use, and the other's is left, whether the app chose it or, as from Android's own output menu,
 * the output came by it itself; an output that takes a while to connect, and shows no device until
 * then, leaves the other playing meanwhile.
 *
 * An output that is not in use shows nothing, its failures included, but that it is
 * [CastFailure.NotAvailable] at all: that shows while no device is chosen and nothing else failed.
 */
internal class CombinedCastOutput(private val outputs: List<CastOutput>, scope: CoroutineScope) :
    CastOutput {
    override val devices: StateFlow<List<CastDevice>> =
        combine(outputs.map { it.devices }) { lists ->
                lists.flatMap { it }.sortedBy { it.name.lowercase() }
            }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val mutableState = MutableStateFlow(CastState())
    override val state: StateFlow<CastState> = mutableState.asStateFlow()

    /** The output that has a device, or the last that had one: why it ended is shown. */
    private var used: CastOutput? = null

    /** The outputs that had a device when last looked at. */
    private var holding = emptySet<CastOutput>()

    init {
        outputs.forEach { output -> scope.launch { output.state.collect { refresh() } } }
    }

    private fun refresh() {
        val holdingNow = outputs.filter { it.state.value.device != null }.toSet()
        val next = (holdingNow - holding).firstOrNull { it !== used }
        holding = holdingNow
        if (next != null) {
            val before = used
            used = next
            before?.leave()
        }
        val shown = used?.state?.value ?: CastState()
        mutableState.value =
            if (shown.device != null || shown.failure != null) shown
            else shown.copy(failure = CastFailure.NotAvailable.takeIf { isMissing() })
    }

    private fun isMissing() = outputs.any { it.state.value.failure == CastFailure.NotAvailable }

    override fun search(on: Boolean) = outputs.forEach { it.search(on) }

    override fun choose(device: CastDevice) {
        outputs
            .find { output ->
                output.devices.value.any { it.id == device.id && it.kind == device.kind }
            }
            ?.choose(device)
        refresh()
    }

    override fun leave() = inUse { leave() }

    override fun load(media: CastMedia) = inUse { load(media) }

    override fun pause() = inUse { pause() }

    override fun stopMedia() = inUse { stopMedia() }

    override fun setVolume(level: Float) = inUse { setVolume(level) }

    /** Gives a command to the output in use, and shows at once what it changed. */
    private fun inUse(command: CastOutput.() -> Unit) {
        used?.command()
        refresh()
    }
}
