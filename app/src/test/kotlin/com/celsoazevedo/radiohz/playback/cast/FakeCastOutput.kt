package com.celsoazevedo.radiohz.playback.cast

import java.net.InetAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** A Cast output whose device does what the test says with [playback]; [calls] is what it heard. */
internal class FakeCastOutput : CastOutput {
    override val devices = MutableStateFlow(listOf(TELEVISION))
    override val state = MutableStateFlow(CastState())
    val calls = mutableListOf<String>()
    var media: CastMedia? = null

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

    override fun load(media: CastMedia) {
        this.media = media
        calls += "load ${media.title}"
        playback(CastPlayback.Loading)
    }

    override fun pause() {
        calls += "pause"
    }

    override fun stopMedia() {
        calls += "stop"
        playback(CastPlayback.Idle)
    }

    override fun setVolume(level: Float) = state.update { it.copy(volume = level) }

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
