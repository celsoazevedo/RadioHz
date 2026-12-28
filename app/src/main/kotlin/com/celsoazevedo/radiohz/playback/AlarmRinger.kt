package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.model.Alarm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Without the station's sound this long after the alarm, the phone's alarm sound rings. */
internal const val NO_SOUND_FALLBACK_MS = 45_000L

/** The same for a station that a try at playing it has failed for: one not only slow. */
internal const val FAILING_FALLBACK_MS = 15_000L

/**
 * With the player reconnecting or waiting for the network this long after the station has sounded,
 * the phone's alarm sound rings.
 */
internal const val STUCK_FALLBACK_MS = 20_000L

/**
 * While ringing, the player tries again this long after it stopped with an error, and then after
 * waits that double, up to the longest: each error asks radio-browser for the station anew.
 */
internal const val FIRST_RETRY_MS = 5_000L
internal const val LONGEST_RETRY_MS = 120_000L

/** With no call, an alarm silenced this long by another app sounds again. */
internal const val RETAKE_FOCUS_MS = 30_000L

/** How loud an alarm whose volume rises starts, of the alarm volume. */
internal const val QUIETEST = 0.1f

private const val LOOK_AGAIN_MS = 5_000L

/** One buzz of the vibration and the pause after it, and how often it is started again. */
private val BUZZ_MS = longArrayOf(0, 500, 1_000)
internal const val VIBRATE_AGAIN_MS = 6_000L
private const val VOLUME_STEP_MS = 500L

/**
 * The sound of one alarm as it rings (docs/playback.md, alarms): its station on Android's alarm
 * stream, or the phone's alarm sound ([PhoneSound]) while the station gives none, both rising to
 * the alarm volume over the alarm's time, with vibration if the alarm has it, also while a call
 * silences it. It holds audio focus itself, since Media3 handles it only for media, and tells
 * [listener] what happens. `Alarms` decides when it starts and ends. Everything runs on the main
 * thread, on the clock of the phone awake, which `Alarms` keeps it.
 */
@OptIn(UnstableApi::class)
internal class AlarmRinger(private val context: Context, private val listener: Listener) {
    interface Listener {
        /** The station or the phone's sound sounds, [phone] says which; it can change. */
        fun onSound(phone: Boolean)

        /**
         * The user paused the station, closed it or chose something else to play: the alarm is
         * answered. Not told when the phone's sound rings alone, without the player.
         */
        fun onAnswered()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(Vibrator::class.java)

    private var alarm: Alarm? = null
    private var player: ExoRadioPlayer? = null
    private var follower: Job? = null
    private var phone: PhoneSound? = null
    private var startedMs = 0L
    private var retryMs = FIRST_RETRY_MS

    /** Whether another app, as a call, has the sound; since when, or since the call's end. */
    private var silenced = false
    private var silencedSinceMs = 0L

    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(ALARM_AUDIO.platformAudioAttributes)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(::onFocusChange, handler)
            .build()

    private val noSound = Runnable { startPhone("no sound from the station in time") }
    private val stuck = Runnable { startPhone("the station stopped sounding") }
    private val retry = Runnable { tryAgain() }
    private val rise = Runnable { showVolume() }
    private val lookAgain = Runnable { whileSilenced() }
    private val askAgain = Runnable { takeFocus() }
    private val vibrateAgain = Runnable { vibrate() }

    /**
     * Rings [alarm], which began [sinceMs] ago: its station with [player], followed in [scope], or
     * with null the phone's alarm sound alone.
     */
    fun start(alarm: Alarm, player: ExoRadioPlayer?, scope: CoroutineScope?, sinceMs: Long = 0) {
        clear(next = player)
        this.alarm = alarm
        this.player = player
        startedMs = SystemClock.elapsedRealtime() - sinceMs
        retryMs = FIRST_RETRY_MS
        if (alarm.vibrate) vibrate()
        if (player == null || scope == null) {
            takeFocus()
            return startPhone()
        }
        player.setSleepTimer(null)
        player.ringOnAlarmStream(true)
        takeFocus()
        val before = player.state.value
        player.playStation(alarm.stationId)
        handler.postDelayed(noSound, NO_SOUND_FALLBACK_MS)
        follower = scope.launch {
            launch { hurryOnceItFails(player) }
            follow(player, alarm.stationId, before)
        }
    }

    /**
     * Ends the sound: the phone's stops, and the player's is media again, playing on if it plays,
     * with audio focus of its own.
     */
    fun stop() {
        if (alarm == null) return
        clear(next = null)
        audio.abandonAudioFocusRequest(focus)
    }

    /** Ends what rings; a player that rings [next] stays on the alarm stream. */
    private fun clear(next: ExoRadioPlayer?) {
        alarm = null
        follower?.cancel()
        follower = null
        handler.removeCallbacksAndMessages(null)
        stopPhone()
        if (player !== next) player?.ringOnAlarmStream(false)
        player = null
        silenced = false
        vibrator.cancel()
    }

    /**
     * Has the phone's sound start sooner once a try at the station has failed. The player shows as
     * connecting all the same: it goes on trying for as long as Keep trying for says.
     */
    private suspend fun hurryOnceItFails(player: ExoRadioPlayer) {
        player.awakeUntilMs.first { it != null }
        if (!handler.hasCallbacks(noSound)) return
        handler.removeCallbacks(noSound)
        val sinceMs = SystemClock.elapsedRealtime() - startedMs
        handler.postDelayed(noSound, (FAILING_FALLBACK_MS - sinceMs).coerceAtLeast(0))
    }

    /** Plays the station if the player has given up, and looks again later until it sounds. */
    private fun tryAgain() {
        player?.play()
        retryMs = (retryMs * 2).coerceAtMost(LONGEST_RETRY_MS)
        handler.postDelayed(retry, retryMs)
    }

    /**
     * Follows the player: the station's sound ends the phone's. The phone's starts at once when the
     * station cannot come, without a network or after an error, and when a station that has sounded
     * stays away; after an error the player tries again. Once the station has loaded, the user's
     * pause, Close or another item loaded answers the alarm. The state [before] the alarm asked for
     * the station stands until its row is read, and an error in it is of an earlier time.
     */
    private suspend fun follow(player: ExoRadioPlayer, id: String, before: PlayerState) {
        var loaded = false
        var sounded = false
        player.state.collect { state ->
            val here = (state.item as? PlayerItem.LiveStation)?.station?.id == id
            val failed = state.status == PlayerStatus.Error && state != before
            if (here && (player.wantsToPlay.value || failed)) loaded = true
            if (
                loaded &&
                    (!here || state.status == PlayerStatus.Paused && !player.wantsToPlay.value)
            ) {
                return@collect listener.onAnswered()
            }
            if (!loaded) return@collect
            when (state.status) {
                PlayerStatus.Playing -> {
                    if (!sounded || phone != null) DebugLog.add("alarms: the station sounds")
                    sounded = true
                    handler.removeCallbacks(noSound)
                    handler.removeCallbacks(stuck)
                    handler.removeCallbacks(retry)
                    retryMs = FIRST_RETRY_MS
                    stopPhone()
                    listener.onSound(phone = false)
                }
                PlayerStatus.Reconnecting,
                PlayerStatus.WaitingForNetwork ->
                    if (!sounded) startPhone("the player is ${state.status}")
                    else if (!handler.hasCallbacks(stuck)) {
                        handler.postDelayed(stuck, STUCK_FALLBACK_MS)
                    }
                PlayerStatus.Error -> {
                    startPhone("the player is ${state.status}")
                    if (!handler.hasCallbacks(retry)) handler.postDelayed(retry, retryMs)
                }
                PlayerStatus.Connecting,
                PlayerStatus.Paused -> Unit
            }
        }
    }

    /**
     * Rings the phone's alarm sound in the station's place, until its sound comes, saying [why] in
     * the debug log when the station's sound was tried.
     */
    private fun startPhone(why: String? = null) {
        val id = alarm?.id
        if (id == null || phone != null) return
        why?.let { DebugLog.add("alarms: alarm $id rings the phone's alarm sound: $it") }
        phone = PhoneSound(context)
        showVolume()
        listener.onSound(phone = true)
    }

    private fun stopPhone() {
        phone?.stop()
        phone = null
    }

    /** Sets the volume for now, and again until it has risen. */
    private fun showVolume() {
        val alarm = alarm ?: return
        handler.removeCallbacks(rise)
        val sinceMs = SystemClock.elapsedRealtime() - startedMs
        val volume = if (silenced) 0f else risen(sinceMs, alarm.riseSeconds)
        player?.setAlarmVolume(volume)
        phone?.volume = volume
        if (volume < 1f && !silenced) handler.postDelayed(rise, VOLUME_STEP_MS)
    }

    /**
     * Takes audio focus. During a call Android refuses it or gives it once the call ends, and the
     * alarm is silent until then. Refused for any other reason, as before the alarm's service is in
     * the foreground, it sounds all the same, and asks again so that other apps pause.
     */
    private fun takeFocus() {
        val given = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        silence(!given && inCall())
        if (!given && !silenced) handler.postDelayed(askAgain, LOOK_AGAIN_MS)
    }

    /**
     * Another app takes the sound, for a while or for good: the alarm is silent until it gives it
     * back, and never ends for it. A sound that only asks others to be quieter changes nothing.
     */
    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> silence(true)
            AudioManager.AUDIOFOCUS_GAIN -> silence(false)
        }
    }

    private fun silence(on: Boolean) {
        if (on != silenced) {
            DebugLog.add(
                if (on) "alarms: silenced: another app has the sound" else "alarms: heard again",
            )
        }
        silenced = on
        handler.removeCallbacks(lookAgain)
        if (on) {
            silencedSinceMs = SystemClock.elapsedRealtime()
            handler.postDelayed(lookAgain, LOOK_AGAIN_MS)
        }
        showVolume()
    }

    /**
     * No app may keep the alarm silent but a call: [RETAKE_FOCUS_MS] after another took the sound,
     * or after a call ended without giving it back, the alarm takes it again.
     */
    private fun whileSilenced() {
        val nowMs = SystemClock.elapsedRealtime()
        if (inCall()) silencedSinceMs = nowMs
        if (nowMs - silencedSinceMs >= RETAKE_FOCUS_MS) takeFocus()
        else handler.postDelayed(lookAgain, LOOK_AGAIN_MS)
    }

    private fun inCall() = audio.mode != AudioManager.MODE_NORMAL

    /**
     * Vibrates until [clear], started again every [VIBRATE_AGAIN_MS]: Android ends any vibration
     * for good as the power button turns the screen off.
     */
    private fun vibrate() {
        handler.postDelayed(vibrateAgain, VIBRATE_AGAIN_MS)
        val pattern = VibrationEffect.createWaveform(BUZZ_MS, /* repeat= */ 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(
                pattern,
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        } else {
            @Suppress("DEPRECATION") // Its replacement came with Android 13.
            vibrator.vibrate(
                pattern,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
        }
    }
}

/**
 * How loud an alarm is [sinceMs] after it began, from 0 to 1 of the alarm volume, when its volume
 * takes [riseSeconds] to rise: slowly at first, as the ear hears it even.
 */
internal fun risen(sinceMs: Long, riseSeconds: Int): Float {
    if (riseSeconds == 0) return 1f
    val part = (sinceMs / (riseSeconds * 1_000f)).coerceIn(0f, 1f)
    return QUIETEST + (1 - QUIETEST) * part * part
}
