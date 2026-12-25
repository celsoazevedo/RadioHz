package com.celsoazevedo.radiohz.data

import android.content.Context
import com.celsoazevedo.radiohz.data.validation.isGloballyRoutable
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit.MINUTES
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * The one place that builds OkHttp clients (docs/architecture.md). Every client it hands out:
 * - sends the User-Agent `RadioHz/<version>`;
 * - contacts only `http` and `https` addresses whose host is globally routable, checked on the
 *   first address and again on every redirect, for names (every address DNS returns) and for
 *   numeric hosts alike;
 * - never moves from `https` to `http` by itself (OkHttp has no such fallback). The stream and logo
 *   clients follow a server's redirect from `https` to `http`, as many stations need; the API
 *   client refuses any `http` address, redirects included;
 * - has time-outs.
 *
 * The clients share one connection pool. Callers use them as they are; a caller that needs
 * something else asks for it here. Size caps are applied while reading, by the callers, with
 * [com.celsoazevedo.radiohz.data.validation.capped].
 *
 * How the address rule holds, in OkHttp 5.5.1:
 * - Names: the client's [Dns] drops every address that is not allowed, before OkHttp connects
 *   (RouteSelector.kt, dnsLookup, line 228: a [Dns] that does not override `newCall` is asked
 *   through `lookup`). Each new connection looks the name up again, so an answer that changes
 *   between look-ups is checked each time.
 * - Numeric hosts never reach the [Dns] (RouteSelector.kt lines 174-182, before the look-up at line
 *   184), so the first address is checked before the call starts, and the target of each redirect
 *   is checked before OkHttp follows it.
 * - Last, for every request, the first and each redirect, the address the connection really reached
 *   is checked once connected and before anything is sent.
 *
 * Limit: when the phone uses a proxy, OkHttp connects only to the proxy and the proxy resolves
 * names itself (RouteSelector.kt lines 148-157), so for names the app cannot see where a request
 * goes; only numeric hosts are checked. A proxy given by a name that resolves to a private address
 * is refused by the same [Dns]; a numeric one works.
 *
 * @constructor For tests only, through `testHttpClientFactory`: [dns] replaces the system's DNS and
 *   [isAllowed] the address rule. The app builds the factory from a [Context].
 */
class HttpClientFactory
internal constructor(
    userAgent: () -> String,
    private val dns: Dns,
    private val isAllowed: (InetAddress) -> Boolean,
) {
    /**
     * The app's factory: the system's DNS and proxy, and the address rule of docs/quality.md. It
     * reads the version name only when the first client is built.
     */
    constructor(
        context: Context,
    ) : this({ "RadioHz/${appVersionName(context)}" }, Dns.SYSTEM, ::isGloballyRoutable)

    private val userAgent by lazy(userAgent)

    private val base by lazy { OkHttpClient.Builder().dns(AllowedDns(dns, isAllowed)).build() }

    private val api by lazy {
        client(httpsOnly = true) {
            followSslRedirects(false)
            connectTimeout(10, SECONDS)
            readTimeout(15, SECONDS)
            callTimeout(30, SECONDS)
        }
    }

    /*
     * The Icecast directory's list is about 9 MB (docs/data.md, the Icecast directory): 5 minutes
     * for the whole call is enough at 256 kbit/s, and the read time-out still ends a stalled one.
     */
    private val icecast by lazy { api.newBuilder().callTimeout(5, MINUTES).build() }

    private val logos by lazy { client(httpsOnly = false) { callTimeout(15, SECONDS) } }

    /*
     * A live stream sends audio without pause (128 kbit/s is 16 KB a second), so 5 seconds with no
     * byte means it has stalled: a connection over a network that went away without a word. The
     * player opens it again underneath while what it has buffered plays (docs/playback.md, live
     * behaviour), so the sooner a dead connection is seen, the less of the buffer it spends.
     */
    private val streams by lazy {
        client(httpsOnly = false) {
            connectTimeout(10, SECONDS)
            readTimeout(5, SECONDS)
            addInterceptor(dropErrorBodies)
        }
    }

    /**
     * The client for the radio-browser API: HTTPS only, 10 s to connect, 15 s per read, and 30 s
     * for the whole call, so a server that sends a byte now and then cannot hold a request for
     * ever.
     */
    internal fun apiClient(): OkHttpClient = api

    /**
     * The client for the Icecast directory's list: the API client, HTTPS only, with its time-outs
     * to connect and to read, and 5 minutes for the whole call.
     */
    internal fun icecastClient(): OkHttpClient = icecast

    /** The client for station logos: 15 s for the whole call. */
    fun logoClient(): OkHttpClient = logos

    /**
     * The client Media3 plays stations and their playlists through, with
     * `OkHttpDataSource.Factory(streamClient())`: 10 s to connect, 5 s per read. The body of an
     * error is never read ([dropErrorBodies]).
     */
    fun streamClient(): OkHttpClient = streams

    private fun client(httpsOnly: Boolean, configure: OkHttpClient.Builder.() -> Unit) =
        AddressGuard(userAgent, isAllowed, httpsOnly).let { guard ->
            base
                .newBuilder()
                .addInterceptor(guard.beforeCall)
                .addNetworkInterceptor(guard.beforeSend)
                .apply(configure)
                .build()
        }
}

/** Thrown when a request would reach an address the app must not contact. */
class AddressRefusedException(message: String) : IOException(message)

/**
 * Looks names up with [delegate], numeric hosts for [refuses] standing for themselves, and keeps
 * only the addresses the rule allows. It must not override [Dns.newCall]: OkHttp asks a [Dns] that
 * keeps the default through [lookup].
 */
private class AllowedDns(
    private val delegate: Dns,
    private val isAllowed: (InetAddress) -> Boolean,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        (numericHost(hostname)?.let(::listOf) ?: delegate.lookup(hostname))
            .filter(isAllowed)
            .ifEmpty {
                throw AddressRefusedException("$hostname has no address the app may contact")
            }
}

/**
 * Whether this client's address rule refuses [url], which another device is to contact by itself.
 * That device looks names up afresh and follows redirects as it likes, so this catches only what
 * the address itself says. A name that cannot be looked up here is not refused: the device may know
 * it.
 */
internal suspend fun OkHttpClient.refuses(url: HttpUrl): Boolean =
    withContext(Dispatchers.IO) {
        try {
            dns.lookup(url.host)
            false
        } catch (_: AddressRefusedException) {
            true
        } catch (_: IOException) {
            false
        }
    }

/**
 * Gives the body of a response that is not a success, after redirects, as empty, closing it unread
 * (docs/data.md, caps and time-outs). Media3 reads an error's body whole into memory, however long,
 * before it fails the load (`OkHttpDataSource.open`, Media3 1.11), so a server that answered a
 * station's request with an error that never ends would fill the app's memory. Nothing in the app
 * reads an error's body.
 */
private val dropErrorBodies = Interceptor { chain ->
    val response = chain.proceed(chain.request())
    if (response.isSuccessful) {
        response
    } else {
        response.close()
        response.newBuilder().body(ByteArray(0).toResponseBody(response.body.contentType())).build()
    }
}

private class AddressGuard(
    private val userAgent: String,
    private val isAllowed: (InetAddress) -> Boolean,
    private val httpsOnly: Boolean,
) {
    /** Sets the User-Agent, and checks the first address before the call connects anywhere. */
    val beforeCall = Interceptor { chain ->
        val request = chain.request()
        checkUrl(request.url)
        chain.proceed(request.newBuilder().header("User-Agent", userAgent).build())
    }

    /**
     * Runs for every request, the first and each redirect, once connected and before anything is
     * sent: checks the address and the address the connection reached. Then, on a redirect, checks
     * where it leads before OkHttp follows it, so a numeric host is never connected to.
     */
    val beforeSend = Interceptor { chain ->
        val request = chain.request()
        checkUrl(request.url)
        val route = chain.connection()?.route() ?: throw AddressRefusedException("No connection")
        if (route.proxy.type() == Proxy.Type.DIRECT) {
            val reached = route.socketAddress.address
            if (reached == null || !isAllowed(reached)) refuse(request.url.host)
        }
        val response = chain.proceed(request)
        val next =
            response.header("Location")?.takeIf { response.isRedirect }?.let(request.url::resolve)
        if (next != null) {
            try {
                checkUrl(next)
            } catch (e: AddressRefusedException) {
                response.close()
                throw e
            }
        }
        response
    }

    private fun checkUrl(url: HttpUrl) {
        if (url.scheme != "https" && (httpsOnly || url.scheme != "http")) {
            throw AddressRefusedException("Scheme ${url.scheme} is not allowed here")
        }
        val numeric = numericHost(url.host)
        if (numeric != null && !isAllowed(numeric)) refuse(url.host)
    }

    private fun refuse(host: String): Nothing =
        throw AddressRefusedException("$host is not an address the app may contact")
}

/**
 * The address of a numeric host, or null for a name (which goes through the [Dns]). OkHttp treats a
 * host as numeric when it holds a colon or only digits and dots (-HostnamesCommon.kt line 34) and
 * then connects to `InetAddress.getByName(host)` (RouteSelector.kt line 179), whose reading of
 * forms such as `2130706433`, `127.1` or `0177.0.0.1` differs between platforms. So only the
 * standard dotted-decimal form is accepted, and any other numeric host is refused. Colons appear
 * only in IPv6 hosts, which OkHttp has already parsed and written in canonical form, so reading one
 * involves no look-up.
 */
internal fun numericHost(host: String): InetAddress? =
    when {
        ':' in host -> InetAddress.getByName(host)
        host.all { it in '0'..'9' || it == '.' } ->
            dottedQuad(host)
                ?: throw AddressRefusedException("$host is not a standard IPv4 address")
        else -> null
    }

private fun dottedQuad(host: String): InetAddress? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val bytes = parts.map { part ->
        val valid = part.length in 1..3 && (part.length == 1 || part[0] != '0')
        val value = if (valid) part.toInt() else return null
        if (value > 255) return null
        value.toByte()
    }
    return InetAddress.getByAddress(bytes.toByteArray())
}

/**
 * Sends [request] with this client and reads its response with [read], on OkHttp's threads; the
 * response is closed after. Any failure, of the call or of [read], is given to the caller, never
 * thrown on OkHttp's thread, where it would end the app. Cancelling the coroutine cancels the call.
 */
internal suspend fun <T> OkHttpClient.fetch(request: Request, read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching { response.use(read) })
                }
            },
        )
    }
