package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.fetch
import com.celsoazevedo.radiohz.data.numericHost
import com.celsoazevedo.radiohz.data.validation.capped
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.time.Duration
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request

/** What a device answered: the status, and the body, whole. */
internal class LocalAnswer(val code: Int, val body: ByteArray)

/** The device was reached, or may have been, and did not answer in time: it may still act. */
internal class NoAnswerException : IOException("No answer in time")

/**
 * The HTTP client for the devices of one [network], apart from the app's other clients, whose rule
 * is the opposite: those contact only public addresses, and this one only devices on the local
 * network. For every request:
 * - the host must be written as numbers, never a name, and be one [LocalNetwork.reaches];
 * - the address the connection reached is checked too, and that it left from the phone's own
 *   address on this network, so not through a VPN's tunnel, before anything is sent;
 * - redirects are not followed, and there is no proxy, cookie, cache or login;
 * - a request is sent once: a repeated Play or Stop could undo what was asked since;
 * - each has a connection of its own, since many devices close them without saying so;
 * - the User-Agent names neither the app nor the phone.
 *
 * What it cannot give: UPnP has neither encryption nor a login, so anyone on the same network can
 * read what is sent, pretend to be a device, or answer in its place. So nothing but a station's
 * address, name and logo address is ever sent, and nothing a device says is trusted.
 */
internal class LocalClient(private val network: LocalNetwork) {
    private val http =
        base
            .newBuilder()
            .socketFactory(network.sockets)
            .addInterceptor(
                Interceptor { chain ->
                    check(chain.request().url)
                    chain.proceed(chain.request())
                },
            )
            .addNetworkInterceptor(
                Interceptor { chain ->
                    val connection =
                        chain.connection() ?: throw AddressRefusedException("No connection")
                    val reached = connection.route().socketAddress.address
                    if (reached == null || !network.reaches(reached)) refuse("$reached")
                    if (connection.socket().localAddress != network.address) {
                        refuse("$reached, reached another way,")
                    }
                    chain.proceed(chain.request())
                },
            )
            .build()

    /**
     * Sends [request] and reads its answer, of at most [maxBytes]: longer ones fail. Fails with
     * [NoAnswerException] after [patience].
     */
    suspend fun send(request: Request, maxBytes: Long, patience: Duration): LocalAnswer {
        val plain =
            request
                .newBuilder()
                .header("User-Agent", USER_AGENT)
                .header("Connection", "close")
                // Without compression, a small answer cannot unfold into a large one.
                .header("Accept-Encoding", "identity")
                .build()
        return withTimeoutOrNull(patience) {
            http.fetch(plain) { response ->
                LocalAnswer(response.code, response.body.source().capped(maxBytes).readByteArray())
            }
        } ?: throw NoAnswerException()
    }

    private fun check(url: HttpUrl) {
        val address = numericHost(url.host)
        if (address == null || !network.reaches(address)) refuse(url.host)
    }

    private fun refuse(host: String): Nothing =
        throw AddressRefusedException("$host is not a device on the local network")

    private companion object {
        const val USER_AGENT = "UPnP/1.1"

        val base: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(Dns { throw AddressRefusedException("Names are not looked up here") })
                .proxy(Proxy.NO_PROXY)
                .followRedirects(false)
                .followSslRedirects(false)
                .cookieJar(CookieJar.NO_COOKIES)
                .retryOnConnectionFailure(false)
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectionPool(ConnectionPool(0, 1, SECONDS))
                .connectTimeout(3, SECONDS)
                // [send] ends each call sooner; these are for what it might miss.
                .readTimeout(30, SECONDS)
                .callTimeout(30, SECONDS)
                .build()
        }
    }
}
