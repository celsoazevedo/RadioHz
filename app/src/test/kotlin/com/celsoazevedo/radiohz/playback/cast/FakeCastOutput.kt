package com.celsoazevedo.radiohz.playback.cast

import java.net.InetAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * A Cast output whose device does what the test says with [playback]; [calls] is what the device
 * heard. As with the real ones, a command given while no device is chosen does nothing; it is kept
 * in [toNoDevice], which `PlayerRig` checks. [devices] are the test's to set, and are there without
 * a search.
 */
class FakeCastOutput : CastOutput {
    override val devices = MutableStateFlow(listOf(TELEVISION))
    override val state = MutableStateFlow(CastState())
    val calls = mutableListOf<String>()
    var media: CastMedia? = null

    /** The commands given while no device was chosen, as by a player that gives to one it left. */
    val toNoDevice = mutableListOf<String>()

    /** Whether the test means to give commands with no device chosen. */
    var expectsNoDevice = false

    /** Whether the app looks for devices now. */
    var searching = false
        private set

    override fun search(on: Boolean) {
        searching = on
    }

    override fun choose(device: CastDevice) {
        state.value =
            CastState(
                device,
                CastLink.Connected,
                volume = 0.5f,
                address = InetAddress.getLoopbackAddress(),
            )
    }

    override fun leave() {
        if (state.value.device == null) return
        calls += "leave"
        state.value = CastState()
    }

    override fun load(media: CastMedia) =
        toDevice("load ${media.title}") {
            this.media = media
            calls += it
            playback(CastPlayback.Loading)
        }

    override fun pause() = toDevice("pause") { calls += it }

    override fun stopMedia() =
        toDevice("stop") {
            calls += it
            playback(CastPlayback.Idle)
        }

    override fun setVolume(level: Float) =
        toDevice("volume $level") {
            state.update { if (it.volume == null) it else it.copy(volume = level) }
        }

    /** Has the device do [work] as [command] asks, or keeps the command while none is chosen. */
    private inline fun toDevice(command: String, work: (String) -> Unit) {
        if (state.value.device == null) toNoDevice += command else work(command)
    }

    /** The connection to the device chosen changes to [link]. */
    fun link(link: CastLink) = state.update { it.copy(link = link) }

    /** Casting ends by itself, for the reason [failure]. */
    fun fail(failure: CastFailure) {
        state.value = CastState(failure = failure)
    }

    fun playback(playback: CastPlayback) = state.update { it.copy(playback = playback) }

    companion object {
        val TELEVISION = CastDevice("tv", "Television", "Chromecast")
        val RECEIVER = CastDevice("receiver", "Hi-fi", "RX-V6A", CastKind.Dlna)
    }
}
