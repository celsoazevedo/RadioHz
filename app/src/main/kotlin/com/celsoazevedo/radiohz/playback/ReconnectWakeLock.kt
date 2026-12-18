package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Keeps the processor awake with a partial wake lock of the app's own while the player tries to
 * reconnect, until the time [until] gives on [clock]'s elapsed real time
 * ([ExoRadioPlayer.awakeUntilMs]; docs/playback.md, live behaviour). Between tries the player stops
 * Media3, which releases its own wake lock, and the player's timers stop while the processor
 * sleeps, so a dropped stream would otherwise come back, or reach the error, late.
 *
 * The lock is taken with a time-out that ends at that time, so Android releases it then even if
 * nothing else does. It is released when [until] becomes null and when [scope] ends.
 */
@OptIn(UnstableApi::class)
internal fun keepAwakeWhileReconnecting(
    context: Context,
    until: StateFlow<Long?>,
    clock: Clock,
    scope: CoroutineScope,
): Job {
    val lock =
        context
            .getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }
    return scope.launch(Dispatchers.Main.immediate) {
        try {
            until.collect { at ->
                val leftMs = if (at == null) 0 else at - clock.elapsedRealtime()
                if (leftMs > 0) lock.acquire(leftMs) else if (lock.isHeld) lock.release()
            }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }
}

/** The wake lock's name, as Android shows it in its battery statistics. */
internal const val WAKE_LOCK_TAG = "RadioHz:reconnecting"
