package com.celsoazevedo.radiohz.playback.cast

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the processor awake with a partial wake lock while a Cast device is chosen in [state]:
 * Media3, which holds one while the phone plays, is stopped then, and the sleep timer and the
 * connection to the device need the app to go on. A device that has not played for
 * [CAST_AWAKE_IDLE] no longer keeps it awake; what someone does there is then seen once the phone
 * wakes. Tries to play do not count: the player says for how long they keep the phone awake
 * ([com.celsoazevedo.radiohz.playback.ExoRadioPlayer.awakeUntilMs]), and with Until you stop it
 * they may never end. It is released when casting ends and when [scope] ends.
 */
@SuppressLint("WakelockTimeout") // For as long as someone casts.
internal fun keepAwakeWhileCasting(
    context: Context,
    state: StateFlow<CastState>,
    scope: CoroutineScope,
): Job {
    val lock =
        context
            .getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, CAST_WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }
    return scope.launch {
        try {
            state
                .map { if (it.device == null) null else it.playback == CastPlayback.Playing }
                .distinctUntilChanged()
                .collectLatest { playing ->
                    if (playing != null) {
                        lock.acquire()
                        if (playing) return@collectLatest
                        delay(CAST_AWAKE_IDLE)
                    }
                    if (lock.isHeld) lock.release()
                }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }
}

/** Long enough to choose a station, or to play one on after a pause on the device. */
internal val CAST_AWAKE_IDLE = 10.minutes

/** The wake lock's name, as Android shows it in its battery statistics. */
internal const val CAST_WAKE_LOCK_TAG = "RadioHz:casting"
