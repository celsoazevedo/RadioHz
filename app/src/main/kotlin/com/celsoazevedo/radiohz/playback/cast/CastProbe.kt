package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Prototype only: for each Chromecast chosen, the log says which networks the phone has and whether
 * the app reaches the device over each, which tells what a VPN does to it. Nothing is sent.
 */
internal suspend fun logTheWayToDevices(context: Context, casting: Flow<CastState>) =
    casting
        .map { if (it.device?.kind == CastKind.Chromecast) it.address else null }
        .distinctUntilChanged()
        .collectLatest { if (it != null) withContext(Dispatchers.IO) { logTheWayTo(context, it) } }

private suspend fun logTheWayTo(context: Context, device: InetAddress) = coroutineScope {
    val networks = phoneNetworks(context).orEmpty()
    for (one in networks) {
        val routes = one.link.routes.filter { it.matches(device) }.map { it.destination }
        val name = "${one.link.interfaceName}${if (one.isVpn) " (VPN)" else ""}"
        CastLog.add("network $name ${one.link.linkAddresses}, its routes to $device: $routes")
    }
    launch { logConnection("as Android routes it", device) { Socket() } }
    for (one in networks.filter { it.isLocal }) {
        launch {
            logConnection("over ${one.link.interfaceName}", device) {
                one.network.socketFactory.createSocket()
            }
        }
    }
}

private fun logConnection(way: String, device: InetAddress, socket: () -> Socket) {
    val result =
        try {
            socket().use {
                it.connect(InetSocketAddress(device, CAST_PORT), WAIT_MS)
                "reached, from ${it.localAddress}"
            }
        } catch (e: IOException) {
            "$e"
        }
    CastLog.add("way to $device $way: $result")
}

private const val CAST_PORT = 8009
private const val WAIT_MS = 5_000
