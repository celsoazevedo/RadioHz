package com.celsoazevedo.radiohz.ui

import android.app.Application
import android.app.UiModeManager
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.recreate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Android is told the mode chosen in Settings (docs/design-system.md, mode), so that the window it
 * shows as the app starts, before the app draws, is light or dark as the app is.
 */
@RunWith(AndroidJUnit4::class)
class NightModeTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val app: @Composable () -> Unit = { RadioHzApp(graph) }

    private fun choose(mode: Mode) {
        runBlocking { graph.settings.update { it.copy(mode = mode) } }
        compose.waitForIdle()
    }

    private val manager
        get() = compose.activity.getSystemService(UiModeManager::class.java)

    private fun told() = shadowOf(manager).applicationNightMode

    /** A mode chosen before the app told Android is told as the app opens. */
    @Test
    fun theModeIsToldAsTheAppOpensAndAsItChanges() {
        choose(Mode.Dark)
        compose.setContent(app)
        compose.waitForIdle()
        assertEquals(UiModeManager.MODE_NIGHT_YES, told())

        choose(Mode.Light)
        assertEquals(UiModeManager.MODE_NIGHT_NO, told())

        choose(Mode.System)
        assertEquals(UiModeManager.MODE_NIGHT_AUTO, told())
    }

    /** Another setting, or a rotation, tells Android nothing: what it was told last stands. */
    @Test
    fun theModeIsNotToldAgainWhileItIsTheSame() {
        choose(Mode.Dark)
        compose.setContent(app)
        compose.waitForIdle()
        // Stands for "not told since".
        manager.setApplicationNightMode(UiModeManager.MODE_NIGHT_CUSTOM)

        runBlocking { graph.settings.update { it.copy(pureBlack = true) } }
        compose.waitForIdle()
        compose.recreate(app)

        assertEquals(UiModeManager.MODE_NIGHT_CUSTOM, told())
    }

    /** Made again for the mode told, the activity would blink: it takes the change itself. */
    @Test
    fun theAppsActivityIsNotMadeAgainForTheMode() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val activity =
            app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)

        assertTrue(activity.configChanges and ActivityInfo.CONFIG_UI_MODE != 0)
    }

    /** Android 11 has nothing to tell it with. */
    @Test
    @Config(sdk = [30])
    fun theAppOpensOnAndroid11() {
        choose(Mode.Dark)
        compose.setContent(app)
        compose.waitForIdle()
    }

    /**
     * The status and navigation bar icons stay readable on the app's colours when the phone's dark
     * theme changes with the app open. On Android 10 and 11 the app's mode does not reach the
     * window, whose own handling of the change sets the icons by the phone's mode.
     */
    @Test
    @Config(sdk = [29])
    fun theBarsIconsFollowTheAppWhenThePhonesModeChanges() {
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        choose(Mode.Dark)
        compose.setContent(app)
        compose.waitForIdle()

        changeThePhonesMode(Configuration.UI_MODE_NIGHT_YES)
        assertDarkIcons(false)
        changeThePhonesMode(Configuration.UI_MODE_NIGHT_NO)
        assertDarkIcons(false)

        choose(Mode.Light)
        changeThePhonesMode(Configuration.UI_MODE_NIGHT_YES)
        assertDarkIcons(true)
        changeThePhonesMode(Configuration.UI_MODE_NIGHT_NO)
        assertDarkIcons(true)
    }

    /** Changes the phone's mode as Android does for an activity that is not made again for it. */
    @Suppress("DEPRECATION") // The activity's own resources are what Android changes.
    private fun changeThePhonesMode(night: Int) {
        compose.runOnUiThread {
            val activity = compose.activity
            val changed = Configuration(activity.resources.configuration)
            changed.uiMode = changed.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night
            activity.resources.updateConfiguration(changed, activity.resources.displayMetrics)
            activity.window.decorView.dispatchConfigurationChanged(changed)
        }
        compose.waitForIdle()
    }

    private fun assertDarkIcons(dark: Boolean) {
        val window = compose.activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals(dark, bars.isAppearanceLightStatusBars)
        assertEquals(dark, bars.isAppearanceLightNavigationBars)
    }
}
