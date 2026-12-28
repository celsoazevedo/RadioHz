package com.celsoazevedo.radiohz.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * The process's one watch of the network, with the one meaning of offline (docs/data.md, being
 * offline): the data layer knows when the phone comes back online (docs/data.md, refreshing), and
 * the player when it is offline (docs/playback.md, live behaviour).
 */
@RunWith(AndroidJUnit4::class)
class NetworkAvailabilityTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    @Before
    fun theDefaultNetworkHasInternet() {
        shadowOf(connectivity)
            .setNetworkCapabilities(
                connectivity.activeNetwork,
                networkCapabilities(internet = true),
            )
    }

    @Test
    fun followsTheDefaultNetwork() {
        val online = DefaultNetwork(context).online
        val callback = shadowOf(connectivity).networkCallbacks.single()
        val wifi = ShadowNetwork.newInstance(1)
        assertTrue(online.value)

        callback.onLost(wifi)
        assertFalse(online.value)

        callback.becomesDefault(wifi, internet = true)
        assertTrue(online.value)
    }

    /** A change of network is not a loss: the old one may be reported lost after the new one. */
    @Test
    fun aChangeOfNetworkKeepsItOnline() {
        val online = DefaultNetwork(context).online
        val callback = shadowOf(connectivity).networkCallbacks.single()
        val wifi = ShadowNetwork.newInstance(1)
        val mobile = ShadowNetwork.newInstance(2)
        callback.becomesDefault(wifi, internet = true)

        callback.becomesDefault(mobile, internet = true)
        callback.onLost(wifi)

        assertTrue(online.value)
        callback.onLost(mobile)
        assertFalse(online.value)
    }

    @Test
    fun startsOfflineWithoutANetwork() {
        shadowOf(connectivity).setDefaultNetworkActive(false)
        shadowOf(connectivity).setActiveNetworkInfo(null)

        val watch = DefaultNetwork(context)
        assertFalse(watch.online.value)
        assertNull(watch.network.value)
    }

    /** Being online is told once: another network, or the same one again, is no change of it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun eachChangeIsToldOnce() =
        runTest(UnconfinedTestDispatcher()) {
            val watch = DefaultNetwork(context)
            val callback = shadowOf(connectivity).networkCallbacks.single()
            val wifi = ShadowNetwork.newInstance(1)
            val mobile = ShadowNetwork.newInstance(2)
            val told = mutableListOf<Boolean>()
            backgroundScope.launch { watch.online.collect { told += it } }

            callback.becomesDefault(wifi, internet = true)
            callback.becomesDefault(mobile, internet = true)
            callback.onLost(mobile)
            callback.becomesDefault(wifi, internet = true)

            assertEquals(listOf(true, false, true), told)
        }

    /** A request asks Android itself, which knows of a change before it has told the watch. */
    @Test
    fun aRequestKnowsWhatTheWatchIsYetToBeTold() {
        val online = DefaultNetwork(context).online
        assertTrue(isOnline(context))

        shadowOf(connectivity)
            .setNetworkCapabilities(
                connectivity.activeNetwork,
                networkCapabilities(internet = false),
            )

        assertFalse(isOnline(context))
        assertTrue(online.value)
    }

    /** A default network without internet capability is no network. */
    @Test
    fun aNetworkWithoutInternetIsOffline() {
        shadowOf(connectivity)
            .setNetworkCapabilities(
                connectivity.activeNetwork,
                networkCapabilities(internet = false),
            )
        val online = DefaultNetwork(context).online
        val callback = shadowOf(connectivity).networkCallbacks.single()
        val wifi = ShadowNetwork.newInstance(1)
        assertFalse(online.value)

        callback.becomesDefault(wifi, internet = true)
        assertTrue(online.value)

        callback.onCapabilitiesChanged(wifi, networkCapabilities(internet = false))
        assertFalse(online.value)

        callback.onCapabilitiesChanged(wifi, networkCapabilities(internet = true))
        assertTrue(online.value)
    }

    /**
     * Which network the phone is online by, for the player to follow (docs/playback.md, live
     * behaviour): the default network's handle, another for another network, the same for the same
     * network found again, and null while offline, for a loss and for a network without internet.
     */
    @Test
    fun theNetworkIsTheDefaultNetworksHandleWhileOnline() {
        val watch = DefaultNetwork(context)
        val callback = shadowOf(connectivity).networkCallbacks.single()
        val wifi = ShadowNetwork.newInstance(1)
        val mobile = ShadowNetwork.newInstance(2)
        assertEquals(connectivity.activeNetwork?.networkHandle, watch.network.value)

        callback.becomesDefault(wifi, internet = true)
        assertEquals(wifi.networkHandle, watch.network.value)

        callback.becomesDefault(mobile, internet = true)
        callback.onLost(wifi)
        assertEquals(mobile.networkHandle, watch.network.value)
        assertNotEquals(wifi.networkHandle, mobile.networkHandle)

        callback.onLost(mobile)
        assertNull(watch.network.value)
        assertFalse(watch.online.value)

        callback.becomesDefault(mobile, internet = true)
        assertEquals(mobile.networkHandle, watch.network.value)

        callback.onCapabilitiesChanged(mobile, networkCapabilities(internet = false))
        assertNull(watch.network.value)
    }

    /** Android's calls for a new default [network]: onAvailable, then its capabilities. */
    private fun ConnectivityManager.NetworkCallback.becomesDefault(
        network: Network,
        internet: Boolean,
    ) {
        onAvailable(network)
        onCapabilitiesChanged(network, networkCapabilities(internet))
    }
}

/**
 * A network's capabilities as Robolectric builds them, with internet capability if [internet]: what
 * makes the phone online. Robolectric's own default network lacks it, so a test that wants the
 * phone online gives it these.
 */
internal fun networkCapabilities(internet: Boolean): NetworkCapabilities =
    ShadowNetworkCapabilities.newInstance().also {
        if (internet) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
