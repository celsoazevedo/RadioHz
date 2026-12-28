package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.RingtoneManager.TYPE_ALARM
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import java.io.File

/** An alarm sound that has not started this long after it was asked to is passed over. */
internal const val SOUND_STARTS_WITHIN_MS = 3_000L

/**
 * The phone's alarm sound, over and over on the alarm stream until [stop]: the one chosen in
 * Android's settings; when that is None, missing or does not play, the first of the phone's own
 * alarm sounds, from Android's list or, failing that, from its files; and on a phone without any,
 * beeps Android makes. Of the chosen sound Android keeps a copy, which can be read without a
 * permission and before the first unlock.
 *
 * Android's player is given what the phone itself opened, never an address: it would fetch one from
 * the network, and any app allowed to change the phone's settings can put one in place of the sound
 * (NetworkRouteRuleTest).
 */
internal class PhoneSound(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null

    private val sounds: Iterator<Uri> =
        sequenceOf(
                { CHOSEN_COPY.toUri() },
                { chosen() },
                { firstListed() },
                { firstFile() },
            )
            .mapNotNull { it() }
            .iterator()

    /** How loud it plays, from 0 to 1 of the alarm volume; the tone only plays or does not. */
    var volume = 0f
        set(value) {
            if (field == value) return
            val sounded = field > 0
            field = value
            player?.setVolume(value, value)
            if (sounded != value > 0) playTone()
        }

    private val passOver = Runnable { if (player?.isPlaying != true) playNext() }
    private val beep = Runnable { playTone() }

    init {
        playNext()
    }

    private fun playNext() {
        handler.removeCallbacks(passOver)
        player?.release()
        player = null
        while (sounds.hasNext()) if (play(sounds.next())) return
        tone =
            try {
                ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
            } catch (_: RuntimeException) {
                null
            }
        playTone()
    }

    /** Has Android play [sound], and says whether it could be opened. */
    @OptIn(UnstableApi::class)
    private fun play(sound: Uri): Boolean {
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(ALARM_AUDIO.platformAudioAttributes)
            context.contentResolver.openAssetFileDescriptor(sound, "r").use { opened ->
                next.setDataSource(checkNotNull(opened))
            }
            next.isLooping = true
            next.setVolume(volume, volume)
            next.setOnPreparedListener { it.start() }
            next.setOnErrorListener { _, _, _ ->
                playNext()
                true
            }
            next.prepareAsync()
        } catch (_: Exception) {
            // Missing, not readable or not a sound: the next one is tried.
            next.release()
            return false
        }
        player = next
        handler.postDelayed(passOver, SOUND_STARTS_WITHIN_MS)
        return true
    }

    /** Three beeps, which Android ends by itself, again each second for as long as it sounds. */
    private fun playTone() {
        handler.removeCallbacks(beep)
        val tone = tone ?: return
        if (volume > 0) {
            tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD)
            handler.postDelayed(beep, BEEP_EVERY_MS)
        } else {
            tone.stopTone()
        }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        tone?.release()
        tone = null
    }

    private fun chosen(): Uri? =
        try {
            RingtoneManager.getActualDefaultRingtoneUri(context, TYPE_ALARM)
        } catch (_: RuntimeException) {
            null
        }

    private fun firstListed(): Uri? =
        try {
            RingtoneManager(context)
                .apply { setType(TYPE_ALARM) }
                .run { if (cursor.moveToFirst()) getRingtoneUri(0) else null }
        } catch (_: RuntimeException) {
            null
        }

    private fun firstFile(): Uri? =
        ALARM_SOUNDS.firstNotNullOfOrNull { File(it).listFiles()?.minOrNull() }?.toUri()

    private companion object {
        /** The tone's three beeps take 750 ms. */
        const val BEEP_EVERY_MS = 1_000L

        /** Android's copy of the chosen alarm sound (`Settings.System`, not in its public API). */
        const val CHOSEN_COPY = "content://settings/system/alarm_alert_cache"

        /** Where Android keeps the phone's own alarm sounds. */
        val ALARM_SOUNDS = listOf("/product/media/audio/alarms", "/system/media/audio/alarms")
    }
}
