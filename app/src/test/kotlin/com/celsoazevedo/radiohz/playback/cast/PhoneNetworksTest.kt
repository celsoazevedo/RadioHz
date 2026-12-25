package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.cast.dlna.localNetworks
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager

/** Looking at the phone's networks while Android refuses to tell. */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [PhoneNetworksTest.Refusing::class])
class PhoneNetworksTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** As some Android 11 devices do. */
    @Implements(ConnectivityManager::class)
    class Refusing : ShadowConnectivityManager() {
        @Implementation
        override fun getAllNetworks(): Array<Network> =
            throw SecurityException("Package android does not belong to 10123")
    }

    @Test
    fun noDeviceIsLookedForAndTheRelayListensNowhere() {
        assertNull(phoneNetworks(context))
        assertEquals(emptyList<Any>(), localNetworks(context))
        assertNull(relayAddress(context, InetAddress.getLoopbackAddress()))
    }
}
