package com.celsoazevedo.radiohz.playback.cast

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The player over the output that casts with Google's library, with Settings' Cast off: the library
 * is never loaded, so it sends Google nothing and Android's output menu offers no Cast devices.
 */
@RunWith(AndroidJUnit4::class)
class GoogleCastSwitchedOffTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val scope = MainScope()
    private val cast = createCastOutput(ApplicationProvider.getApplicationContext(), scope)
    private val rig = PlayerRig(cast)

    @After
    fun tearDown() {
        rig.close()
        scope.cancel()
    }

    @Test
    fun theLibraryIsNeverLoaded() {
        rig.settings.settings.update { it.copy(cast = false) }
        rig.passTime(0)
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        rig.player.playStation(rig.station("/live").id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertNull(CastContext.getSharedInstance())
        // Nor was it tried: a try without Google Play services, as here, says so.
        assertEquals(CastState(), cast.state.value)
        assertEquals(emptyList<CastDevice>(), cast.devices.value)
    }

    /** A search loads it, which shows here as a try that fails without Google Play services. */
    @Test
    fun aSearchTriesToLoadIt() {
        cast.search(true)
        rig.runUntil { cast.state.value.failure == CastFailure.NotAvailable }
        assertTrue("cast: search started" in log.lines())
    }
}
