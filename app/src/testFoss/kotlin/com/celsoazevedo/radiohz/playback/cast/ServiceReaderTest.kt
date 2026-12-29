package com.celsoazevedo.radiohz.playback.cast

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.DebugLogLines
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Reading the records of services found, where some devices never answer. */
@RunWith(AndroidJUnit4::class)
class ServiceReaderTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    /** What each manager was asked and has not answered, in the order the managers were made. */
    private val managers = mutableListOf<MutableMap<String, NsdManager.ResolveListener>>()
    private val found = mutableListOf<String>()
    private val reader =
        ServiceReader(
            newManager = {
                val open = mutableMapOf<String, NsdManager.ResolveListener>()
                managers += open
                ({ service, listener ->
                    // Android refuses a second question while the first waits.
                    check(open.isEmpty())
                    open[service.serviceName] = listener
                })
            },
            main = { it.run() },
            most = 3,
        ) { name, _ ->
            found += name
        }

    private fun service(name: String) = NsdServiceInfo().apply { serviceName = name }

    private fun answer(name: String) {
        val open = managers.first { name in it }
        open.remove(name)!!.onServiceResolved(service(name))
    }

    @Test
    fun aDeviceThatNeverAnswersHidesNoOther() {
        reader.read(service("silent"))
        reader.read(service("kitchen"))
        reader.read(service("bedroom"))
        answer("kitchen")
        answer("bedroom")
        assertEquals(listOf("kitchen", "bedroom"), found)
        // The next search, with the same devices.
        reader.stop()
        listOf("silent", "kitchen", "bedroom").forEach { reader.read(service(it)) }
        answer("bedroom")
        answer("kitchen")
        assertEquals(4, found.size)
        assertEquals("Managers are used again", 3, managers.size)
        answer("silent")
        assertEquals("silent", found.last())
    }

    @Test
    fun aServiceFoundOnTwoNetworksIsReadOnce() {
        reader.read(service("kitchen"))
        reader.read(service("kitchen"))
        assertEquals(1, managers.size)
        answer("kitchen")
        assertEquals(listOf("kitchen"), found)
    }

    @Test
    fun withAllManagersTakenAServiceWaitsUntilOneIsFree() {
        for (name in listOf("a", "b", "c", "d", "e")) reader.read(service(name))
        assertEquals(3, managers.size)
        managers[1].remove("b")!!.onResolveFailed(service("b"), NsdManager.FAILURE_INTERNAL_ERROR)
        assertEquals(setOf("d"), managers[1].keys)
        reader.stop()
        answer("d")
        assertEquals("What waited for a turn is forgotten", emptySet<String>(), managers[1].keys)
        // Not which: a service is named after its device's ID.
        assertEquals(listOf("cast: a service could not be read: code 0"), log.lines())
    }

    @Test
    fun whatADeviceSaysOfItselfIsCleaned() {
        fun device(vararg record: Pair<String, String>) =
            castDeviceOf("Chromecast-1", record.associate { (k, v) -> k to v.toByteArray() })
        assertEquals(
            CastDevice("1", "Living room TV", "Chromecast"),
            device("id" to "1", "fn" to " Living\nroom \u202ETV\u0000", "md" to "Chromecast"),
        )
        assertEquals(60, device("fn" to "x".repeat(200)).name.length)
        assertEquals("Nest Mini", device("fn" to "\u200B", "md" to "Nest Mini").name)
        assertEquals(CastDevice("Chromecast-1", "Chromecast-1", null), device())
        assertEquals("", castDeviceOf("\u200B", emptyMap()).name)
    }

    /** The first bit of `ca` is a screen: a Chromecast has one, a speaker or a group has none. */
    @Test
    fun whatADeviceIsComesFromItsCapabilities() {
        fun screen(ca: String) =
            castDeviceOf("Chromecast-1", mapOf("ca" to ca.toByteArray())).hasScreen
        assertEquals(true, screen("465413"))
        assertEquals(false, screen("199172"))
        assertEquals(null, screen("?"))
        assertEquals(null, castDeviceOf("Chromecast-1", emptyMap()).hasScreen)
    }
}
