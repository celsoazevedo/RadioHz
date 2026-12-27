package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.celsoazevedo.radiohz.data.DebugLog
import java.util.concurrent.Executor

/** Asks Android for the record of a service, and gives the answer to the listener. */
internal typealias ServiceQuestion = (NsdServiceInfo, NsdManager.ResolveListener) -> Unit

/**
 * Reads the records of services found before Android 14, which has a better way. There an
 * [NsdManager] takes one question at a time, waits for its answer without end, and cannot take the
 * question back; and a device that was unplugged is still announced for over an hour, but never
 * answers. So each question has a manager of its own ([newManager]), which is used again once it is
 * answered, and a question outlives the search it is from: its answer, should it come, is [found]
 * all the same.
 *
 * Managers last as long as the app, so there are at most [most]; with that many devices silent,
 * others wait. Called on the main thread, where [main] has the answers come too.
 */
@Suppress("DEPRECATION") // The way to read a service before Android 14.
internal class ServiceReader(
    private val newManager: () -> ServiceQuestion,
    private val main: Executor,
    private val most: Int = 8,
    private val found: (name: String, info: NsdServiceInfo) -> Unit,
) {
    constructor(
        context: Context,
        found: (name: String, info: NsdServiceInfo) -> Unit,
    ) : this({ managerOfItsOwn(context)::resolveService }, context.mainExecutor, found = found)

    private val free = ArrayDeque<ServiceQuestion>()
    private var made = 0

    /** The names asked about and not answered yet. */
    private val asked = mutableSetOf<String>()
    private val waiting = ArrayDeque<NsdServiceInfo>()

    fun read(service: NsdServiceInfo) {
        if (service.serviceName in asked || waiting.any { it.serviceName == service.serviceName }) {
            return
        }
        waiting += service
        askNext()
    }

    /** Forgets what waits for its turn. */
    fun stop() = waiting.clear()

    private fun askNext() {
        if (waiting.isEmpty()) return
        val manager =
            free.removeLastOrNull() ?: if (made < most) newManager().also { made++ } else return
        val service = waiting.removeFirst()
        val name = service.serviceName
        asked += name
        manager(
            service,
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = answered {
                    DebugLog.add("$name could not be read: $errorCode")
                }

                override fun onServiceResolved(info: NsdServiceInfo) = answered {
                    found(name, info)
                }

                private fun answered(action: () -> Unit) = main.execute {
                    asked -= name
                    free += manager
                    action()
                    askNext()
                }
            },
        )
    }
}

/** Android gives each context a manager of its own, and the same one each time. */
private fun managerOfItsOwn(context: Context): NsdManager =
    context
        .createConfigurationContext(context.resources.configuration)
        .getSystemService(NsdManager::class.java)
