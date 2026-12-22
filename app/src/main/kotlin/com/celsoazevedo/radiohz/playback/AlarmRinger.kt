package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.TrialAlarm
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Snooze rings again this long after it is pressed. */
internal const val SNOOZE_MS = 10 * 60_000L

/** Ringing stops by itself after this long. */
internal const val LONGEST_RING_MS = 30 * 60_000L

/** Without the station's sound this long after the alarm, the phone's alarm sound rings. */
internal const val NO_SOUND_FALLBACK_MS = 45_000L

/**
 * With the player reconnecting, waiting for the network or failed this long while ringing, the
 * phone's alarm sound rings.
 */
internal const val STUCK_FALLBACK_MS = 20_000L

/** While ringing, the player tries again this long after it stopped with an error. */
internal const val RETRY_AFTER_ERROR_MS = 5_000L

/** How long after the alarm the playback service must be in the foreground. */
internal const val FOREGROUND_CHECK_MS = 10_000L

/** The longest the alarm's own wake lock is held: until the station plays or the fallback rings. */
internal const val RING_WAKE_LOCK_MS = NO_SOUND_FALLBACK_MS + 15_000L

/**
 * Rings the one alarm (docs/features/alarm.md, docs/playback.md, the alarm): plays its station on
 * Android's alarm stream, holding audio focus itself, and rings the phone's own alarm sound in its
 * place while the station gives no sound ([NO_SOUND_FALLBACK_MS], [STUCK_FALLBACK_MS]), until the
 * station's sound comes. Stop, Snooze, the user's pause, Close, another station chosen, a lasting
 * loss of audio focus, or [LONGEST_RING_MS] end the ringing; the player's sound is then media
 * again. Everything runs on the main thread.
 */
@OptIn(UnstableApi::class)
internal class AlarmRinger(
    private val context: Context,
    private val player: ExoRadioPlayer,
    private val settings: SettingsRepository,
    private val schedule: () -> Unit,
    private val scope: CoroutineScope,
) {
    private val mutableRinging = MutableStateFlow(false)

    /** Whether the alarm rings now: the notification shows Snooze and Stop in place of Close. */
    val ringing: StateFlow<Boolean> = mutableRinging.asStateFlow()

    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val wakeLock =
        context
            .getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, RING_WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }

    private var ringJob: Job? = null
    private var fallback: Fallback? = null
    private var muted = false

    private val focusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(ALARM_AUDIO.platformAudioAttributes)
            .setOnAudioFocusChangeListener(::onFocusChange, handler)
            .build()

    private val noSound = Runnable { startFallback() }
    private val stuck = Runnable { startFallback() }
    private val retry = Runnable { player.play() }
    private val longest = Runnable { stop(snooze = false) }
    private val foregroundCheck = Runnable {
        if (!playbackServiceInForeground(context)) startFallback()
    }

    /**
     * The alarm clock's ring: wakes the phone and plays the alarm's station, called by the alarm's
     * receiver on the main thread, within the time Android lets an alarm start a foreground
     * service. The wake lock keeps the phone awake while the settings and the station are read.
     */
    fun ring() {
        if (mutableRinging.value) endRinging()
        wakeLock.acquire(RING_WAKE_LOCK_MS)
        ringJob?.cancel()
        ringJob = scope.launch {
            val alarm =
                try {
                    settings.settings.first().alarm
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            val id = alarm?.stationId?.takeIf { alarm.on }
            if (id == null) {
                wakeLock.release()
                return@launch
            }
            nextAfterRing(alarm)
            schedule()
            start(id)
        }
    }

    /**
     * After it rings, a snooze is spent and an alarm for once is turned off; a repeating alarm is
     * then set for its next day ([schedule]), since a write that changes nothing sets nothing.
     */
    private suspend fun nextAfterRing(alarm: TrialAlarm) {
        try {
            settings.update {
                it.copy(
                    alarm = it.alarm.copy(on = alarm.days.isNotEmpty(), snoozedUntil = null),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The alarm rings whatever the write does.
        }
    }

    private suspend fun start(id: String) {
        mutableRinging.value = true
        muted = false
        player.setSleepTimer(null)
        player.ringOnAlarmStream(true)
        audio.requestAudioFocus(focusRequest)
        player.playStation(id)
        handler.postDelayed(noSound, NO_SOUND_FALLBACK_MS)
        handler.postDelayed(foregroundCheck, FOREGROUND_CHECK_MS)
        handler.postDelayed(longest, LONGEST_RING_MS)
        follow(id)
    }

    /**
     * Follows the player while ringing: the station's sound ends the fallback; reconnecting,
     * waiting for the network or an error held too long starts it, and after an error the player
     * tries again. Once the station has loaded, the user's pause, Close, or another item loaded
     * ends the ringing.
     */
    private suspend fun follow(id: String) {
        var loaded = false
        player.state.collect { state ->
            val here = (state.item as? PlayerItem.LiveStation)?.station?.id == id
            if (here && player.wantsToPlay.value) loaded = true
            if (
                loaded &&
                    (!here || state.status == PlayerStatus.Paused && !player.wantsToPlay.value)
            ) {
                return@collect stop(snooze = false, pause = false)
            }
            if (!here) return@collect
            when (state.status) {
                PlayerStatus.Playing -> {
                    handler.removeCallbacks(noSound)
                    handler.removeCallbacks(stuck)
                    stopFallback()
                    if (wakeLock.isHeld) wakeLock.release()
                }
                PlayerStatus.Reconnecting,
                PlayerStatus.WaitingForNetwork,
                PlayerStatus.Error -> {
                    if (!handler.hasCallbacks(stuck)) handler.postDelayed(stuck, STUCK_FALLBACK_MS)
                    if (state.status == PlayerStatus.Error && !handler.hasCallbacks(retry)) {
                        handler.postDelayed(retry, RETRY_AFTER_ERROR_MS)
                    }
                }
                PlayerStatus.Connecting,
                PlayerStatus.Paused -> handler.removeCallbacks(stuck)
            }
        }
    }

    /**
     * Ends the ringing: Stop, or with [snooze] Snooze, which rings again in [SNOOZE_MS]. With
     * [pause], the station stops too; the user's own pause, Close or another station has already
     * done what it does.
     */
    fun stop(snooze: Boolean, pause: Boolean = true) {
        if (!mutableRinging.value) return
        if (pause) player.pause()
        endRinging()
        if (snooze) {
            val until = Instant.now().toEpochMilli() + SNOOZE_MS
            scope.launch {
                try {
                    settings.update {
                        it.copy(alarm = it.alarm.copy(on = true, snoozedUntil = until))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Nothing to tell: the snooze is lost, as the ringing has ended.
                }
            }
        }
    }

    private fun endRinging() {
        mutableRinging.value = false
        ringJob?.cancel()
        ringJob = null
        handler.removeCallbacksAndMessages(null)
        stopFallback()
        player.ringOnAlarmStream(false)
        audio.abandonAudioFocusRequest(focusRequest)
        if (wakeLock.isHeld) wakeLock.release()
    }

    /**
     * Audio focus while ringing: lost for a while, as to a call or another alarm, the sound is
     * silenced until it comes back; lost for good, as to another app's music, the ringing ends.
     * Neither starts the fallback.
     */
    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> stop(snooze = false)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> mute(true)
            AudioManager.AUDIOFOCUS_GAIN -> mute(false)
        }
    }

    private fun mute(on: Boolean) {
        muted = on
        player.muteForFocusLoss(on)
        fallback?.mute(on)
    }

    /** Rings the phone's alarm sound in the station's place, until its sound comes. */
    private fun startFallback() {
        if (!mutableRinging.value || fallback != null) return
        fallback = Fallback(context).also { it.mute(muted) }
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun stopFallback() {
        fallback?.stop()
        fallback = null
    }
}

/**
 * The phone's alarm sound, looping on the alarm stream: the one chosen in Android's settings, or
 * the first of the phone's own alarm sounds when that is None, or, on a phone without any, a tone
 * Android makes.
 */
private class Fallback(context: Context) {
    private val ringtone: Ringtone? =
        listOfNotNull(
                RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM),
                firstAlarmSound(context),
            )
            .firstNotNullOfOrNull { RingtoneManager.getRingtone(context, it) }
            ?.apply {
                audioAttributes = ALARM_AUDIO.platformAudioAttributes
                isLooping = true
                play()
            }

    private val tone: ToneGenerator? =
        if (ringtone != null) null
        else
            try {
                ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME).apply {
                    startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK)
                }
            } catch (_: RuntimeException) {
                null
            }

    fun mute(on: Boolean) {
        ringtone?.volume = if (on) 0f else 1f
        if (on) tone?.stopTone() else tone?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK)
    }

    fun stop() {
        ringtone?.stop()
        tone?.release()
    }
}

private fun firstAlarmSound(context: Context) =
    try {
        RingtoneManager(context)
            .apply { setType(RingtoneManager.TYPE_ALARM) }
            .run { if (cursor.moveToFirst()) getRingtoneUri(0) else null }
    } catch (_: RuntimeException) {
        null
    }

/** The alarm's wake lock's name, as Android shows it in its battery statistics. */
internal const val RING_WAKE_LOCK_TAG = "RadioHz:alarm"
