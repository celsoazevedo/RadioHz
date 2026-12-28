package com.celsoazevedo.radiohz.playback.cast

import android.annotation.SuppressLint
import android.content.Context
import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.validation.isGloballyRoutable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** Opens TLS connections to Cast devices on the local network. */
internal class CastSockets(private val context: Context) {
    /** Opens a connection to the device, which must be on a network it shares with the phone. */
    suspend fun open(to: CastEndpoint): CastConnection {
        if (!isNear(to.address, phoneAddresses(context))) {
            throw AddressRefusedException("${to.address} is not on the local network")
        }
        return encrypted(connectFirst(ways(to.address), InetSocketAddress(to.address, to.port)))
    }

    /**
     * The ways to a socket that may reach [device]: over a Wi-Fi or Ethernet network connected now,
     * the device's own first; then as Android routes it, which reaches one on the phone's own
     * hotspot. A VPN that does not let apps bypass it refuses the first. It may still leave the
     * local network alone, or take the connection and pass it on to the device, as ad blockers and
     * firewalls that work as a VPN do; whoever answers is asked for its proof all the same. The
     * networks are looked up each time: once Wi-Fi drops, its network never works again, though
     * Wi-Fi comes back.
     */
    private fun ways(device: InetAddress): List<() -> Socket> =
        phoneNetworks(context)
            .orEmpty()
            .filter { it.isLocal }
            .sortedByDescending { it.holds(device) }
            .map { { it.network.socketFactory.createSocket() } } + { Socket() }

    /** Whether [device] is on this network itself, and not behind its gateway. */
    private fun PhoneNetwork.holds(device: InetAddress): Boolean =
        link.routes.any { !it.isDefaultRoute && it.matches(device) }
}

/**
 * Whether [device] can be on a network it shares with the phone, whose addresses are [phone]: on
 * one of them itself or, as behind a second router, at an address that means nothing on the
 * internet. Never the phone itself, nor on mobile data or a VPN: anyone on the network can announce
 * a device at any address.
 */
internal fun isNear(device: InetAddress, phone: List<PhoneAddress>): Boolean {
    val (away, near) = phone.partition { it.away }
    return when {
        device.isLoopbackAddress || device.isAnyLocalAddress -> false
        phone.any { it.address == device } -> false
        near.any { it.reaches(device) } -> true
        else -> !isGloballyRoutable(device) && away.none { it.reaches(device) }
    }
}

/**
 * [plain], connected to a Cast device, as an encrypted connection; it is closed when that fails,
 * takes longer than [limit] or is cancelled, however the device drags it out. Cast devices have
 * certificates of their own making, which nothing on the phone vouches for, so none is checked
 * here: the device proves itself over the connection made ([CastAuthentication]).
 */
internal suspend fun encrypted(plain: Socket, limit: Duration = ENCRYPTED_WITHIN): CastConnection =
    coroutineScope {
        var done = false
        try {
            // Its failure is a result: thrown, it would hide that this was cancelled.
            val connection =
                async(Dispatchers.IO) {
                    try {
                        Result.success(shakeHands(plain))
                    } catch (e: IOException) {
                        Result.failure(e)
                    }
                }
            withTimeoutOrNull(limit) { connection.await().getOrThrow() }?.also { done = true }
                ?: throw IOException("The device did not finish connecting")
        } finally {
            // Ends the handshake, which blocks.
            if (!done) plain.close()
        }
    }

private fun shakeHands(plain: Socket): CastConnection {
    val to = plain.inetAddress.hostAddress
    val tls =
        tlsWithoutChecks.socketFactory.createSocket(plain, to, plain.port, /* autoClose= */ true)
            as SSLSocket
    // Its own: an encrypted socket may not heed the time-out of the plain one it wraps.
    tls.soTimeout = SILENT_MS
    tls.startHandshake()
    val certificate = tls.session.peerCertificates.first() as X509Certificate
    return CastConnection(tls, CastAuthentication(certificate), plain)
}

private val tlsWithoutChecks: SSLContext by lazy {
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    val trustAll =
        object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) = Unit

            override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) = Unit

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }
}

private val ENCRYPTED_WITHIN = 10.seconds

private const val CONNECT_MS = 5_000

/** Three heartbeats without a word: the connection is dead. */
internal const val SILENT_MS = 15_000

/**
 * A socket connected to [to], by the first of [ways] that works. A device that does not answer in
 * time ends the search: the way there was open, and the others would only wait again.
 */
internal fun connectFirst(ways: List<() -> Socket>, to: InetSocketAddress): Socket {
    var refused: IOException? = null
    for (way in ways) {
        try {
            val socket = way()
            try {
                socket.connect(to, CONNECT_MS)
                socket.soTimeout = SILENT_MS
                socket.tcpNoDelay = true
                return socket
            } catch (e: IOException) {
                socket.close()
                throw e
            }
        } catch (e: SocketTimeoutException) {
            throw e
        } catch (e: IOException) {
            refused = e
        }
    }
    throw refused ?: IOException("No way to the device")
}
