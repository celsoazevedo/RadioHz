package com.celsoazevedo.radiohz.ui.alarms

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.RadioHzApplication
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.playback.ACTION_KEEP_LISTENING
import com.celsoazevedo.radiohz.playback.ACTION_SHOW_NOW_PLAYING
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.showIntent
import com.celsoazevedo.radiohz.ui.components.LocalLogoClears
import com.celsoazevedo.radiohz.ui.components.LocalLogoLoader
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.ProvideFailedLogos
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.settings.Appearance
import com.celsoazevedo.radiohz.ui.settings.appearance
import com.celsoazevedo.radiohz.ui.shownConfiguration
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The ringing alarm over the lock screen (docs/features/alarms.md): the alarm's full-screen
 * notification opens it, it turns the screen on and keeps it on, and it closes once nothing rings,
 * whatever ended it. It is a task of its own, kept out of the recent apps, so that it never brings
 * the app itself over the lock screen. Leaving it leaves the alarm ringing: only its buttons and
 * the notification's end it, of which Keep listening comes here too ([ACTION_KEEP_LISTENING]). The
 * volume keys set the alarm volume.
 */
class RingingActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(shownConfiguration(newBase))
    }

    private val graph
        get() = (application as RadioHzApplication).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            SystemBarStyle.dark(Color.TRANSPARENT),
            SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val ringing = graph.alarmControls.ringing
        if (ringing.value == null) {
            // Over already, or opened again after Android ended the app.
            finishAndRemoveTask()
            return
        }
        // Android makes the page again with the intent that opened it.
        if (savedInstanceState == null && intent.action == ACTION_KEEP_LISTENING) {
            if (keepListening()) {
                finishAndRemoveTask()
                return
            }
        }
        lifecycleScope.launch {
            ringing.first { it == null }
            finishAndRemoveTask()
        }
        // Before Android 13 the app applies a language chosen in Settings itself, and makes only
        // the page it was chosen on again (chooseLanguage). From then on Android makes both again.
        if (Build.VERSION.SDK_INT < 33) {
            lifecycleScope.launch {
                (application as RadioHzApplication).languages.drop(1).collect { recreate() }
            }
        }
        volumeControlStream = AudioManager.STREAM_ALARM
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { Ringing(graph, onKeepListening = { keepListening() }) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_KEEP_LISTENING) keepListening()
    }

    /**
     * The station goes on in Now playing. A locked device asks to be unlocked first, and shows the
     * lock screen if it is not: the app waits under it. Both are asked for before the alarm ends,
     * as this activity ends with it. Returns whether the station could be kept: from the
     * notification on the lock screen the press comes once the device is unlocked, when the station
     * may have failed, and the alarm then rings on, on its page.
     */
    private fun keepListening(): Boolean {
        val controls = graph.alarmControls
        if (controls.ringing.value?.canKeep != true) return false
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, null)
        startActivity(showIntent(this, ACTION_SHOW_NOW_PLAYING))
        controls.keepListening()
        return true
    }
}

/** The page of the alarm that rings, in the app's theme, always dark. */
@Composable
private fun Ringing(graph: AppGraph, onKeepListening: () -> Unit) {
    val appearance by
        remember(graph) {
                graph.settings.settings
                    .map<_, Appearance?> { it.appearance }
                    // Settings that cannot be read leave the default colours: the alarm rings.
                    .catch { emit(DefaultAppearance) }
            }
            .collectAsStateWithLifecycle(initialValue = null)
    val ringing by graph.alarmControls.ringing.collectAsStateWithLifecycle()
    val player by graph.player.state.collectAsStateWithLifecycle()
    val current = appearance ?: return
    // Nothing rings: the activity is closing.
    val alarm = ringing ?: return
    RadioHzTheme(current.theme, Mode.Dark, current.pureBlack, current.wallpaperColours) {
        CompositionLocalProvider(
            LocalLogoLoader provides graph.logos.imageLoader,
            LocalLogoClears provides graph.logos.clears.collectAsStateWithLifecycle().value,
            LocalWindowLayout provides WindowLayout.of(currentWindowAdaptiveInfoV2()),
        ) {
            ProvideFailedLogos {
                RingingScreen(
                    alarm,
                    (player.song as? SongState.Known)?.song,
                    onSnooze = graph.alarmControls::snooze,
                    onStop = graph.alarmControls::stop,
                    onKeepListening = onKeepListening,
                )
            }
        }
    }
}

/** The app's colours as they are before the user changes them. */
private val DefaultAppearance = com.celsoazevedo.radiohz.data.model.Settings().appearance
