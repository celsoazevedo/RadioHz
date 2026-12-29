package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A device found, and where it answers. */
internal data class CastEndpoint(val device: CastDevice, val address: InetAddress, val port: Int)

/**
 * Looks for Cast devices with Android's own service discovery (mDNS). A device's name in the
 * network is an ID; the name its owner gave it (`fn`), its model (`md`) and its lasting ID (`id`)
 * are in its record. All calls and results are on the main thread.
 */
internal class CastDiscovery(private val context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val mutableFound = MutableStateFlow<Map<String, CastEndpoint>>(emptyMap())

    /** What was found, by service name. */
    val found: StateFlow<Map<String, CastEndpoint>> = mutableFound.asStateFlow()

    private var search: Search? = null

    /** Before Android 14, whose way to read a service this is not. */
    @Suppress("DEPRECATION")
    private val reader =
        ServiceReader(context) { name, info -> search?.add(name, info, listOfNotNull(info.host)) }

    fun start() {
        if (search != null) return
        search = Search().also { it.start() }
    }

    fun stop() {
        search?.stop()
        search = null
    }

    private inner class Search : NsdManager.DiscoveryListener {
        private var running = false
        private var ended = false
        private val watches = mutableMapOf<String, NsdManager.ServiceInfoCallback>()

        fun start() {
            mutableFound.value = emptyMap()
            try {
                nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, this)
            } catch (e: RuntimeException) {
                // Refused without Android 17's permission.
                castLog("search refused: $e")
                ended = true
            }
        }

        fun stop() {
            ended = true
            if (Build.VERSION.SDK_INT >= 34) unwatchAll() else reader.stop()
            if (running) stopping { nsd.stopServiceDiscovery(this) }
            running = false
        }

        @RequiresApi(34)
        private fun unwatchAll() {
            watches.values.forEach(::unwatch)
            watches.clear()
        }

        @RequiresApi(34)
        private fun unwatch(callback: NsdManager.ServiceInfoCallback) = stopping {
            nsd.unregisterServiceInfoCallback(callback)
        }

        /** Runs [action], which throws when Android has dropped the listener already. */
        private fun stopping(action: () -> Unit) {
            try {
                action()
            } catch (e: IllegalArgumentException) {
                castLog("search had stopped already: $e")
            }
        }

        override fun onDiscoveryStarted(serviceType: String) = onMain {
            castLog("search started")
            running = true
            if (ended) stop()
        }

        override fun onServiceFound(service: NsdServiceInfo) = onMain {
            // Not its name, which holds the device's ID.
            castLog("a service found")
            if (ended) return@onMain
            if (Build.VERSION.SDK_INT >= 34) watch(service) else reader.read(service)
        }

        override fun onServiceLost(service: NsdServiceInfo) = onMain {
            if (Build.VERSION.SDK_INT >= 34) {
                watches.remove(service.serviceName)?.let(::unwatch)
            }
            lose(service.serviceName)
        }

        private fun lose(name: String) {
            val gone = found.value[name] ?: return
            castLog("gone ${gone.device.forLog()}")
            mutableFound.update { it - name }
        }

        override fun onDiscoveryStopped(serviceType: String) = Unit

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            castLog("search failed: code $errorCode")
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            castLog("search did not stop: code $errorCode")
        }

        @RequiresApi(34)
        private fun watch(service: NsdServiceInfo) {
            val name = service.serviceName
            if (name in watches || watches.size >= MOST_CAST_DEVICES) return
            val callback =
                object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        castLog("a service could not be read: code $errorCode")
                        watches.remove(name)
                    }

                    override fun onServiceUpdated(info: NsdServiceInfo) =
                        add(name, info, info.hostAddresses)

                    override fun onServiceLost() = lose(name)

                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
            watches[name] = callback
            nsd.registerServiceInfoCallback(service, context.mainExecutor, callback)
        }

        fun add(name: String, info: NsdServiceInfo, addresses: List<InetAddress>) {
            if (ended) return
            val address =
                addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull() ?: return
            if (name !in found.value && found.value.size >= MOST_CAST_DEVICES) return
            val device = castDeviceOf(name, info.attributes)
            castLog("found ${device.forLog()}")
            mutableFound.update { it + (name to CastEndpoint(device, address, info.port)) }
        }
    }

    /** Runs [action] on the main thread: NsdManager calls back on a thread of its own. */
    private fun onMain(action: () -> Unit) = context.mainExecutor.execute(action)

    private companion object {
        const val SERVICE = "_googlecast._tcp"
    }
}

/** The device announced as [service] with this [record]. */
internal fun castDeviceOf(service: String, record: Map<String, ByteArray?>): CastDevice {
    fun raw(key: String) = record[key]?.decodeToString()
    val model = castDeviceText(raw("md"))
    return CastDevice(
        id = raw("id")?.trim()?.ifEmpty { null } ?: service,
        name = castDeviceText(raw("fn")) ?: model ?: castDeviceText(service).orEmpty(),
        model = model,
        hasScreen = raw("ca")?.trim()?.toIntOrNull()?.let { it and VIDEO_OUT != 0 },
    )
}

/** The bit of a device's capabilities, its record's `ca`, that says it shows pictures. */
private const val VIDEO_OUT = 1
