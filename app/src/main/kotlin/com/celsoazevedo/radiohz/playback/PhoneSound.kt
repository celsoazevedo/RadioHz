package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import java.io.File

/** An alarm sound that has not started this long after it was asked to is passed over. */
internal const val SOUND_STARTS_WITHIN_MS = 3_000L

/**
 * The phone's alarm sound, over and over on the alarm stream until [stop]: the one chosen in
 * Android's settings; when that is None, missing or does not play, the first of the phone's own
 * alarm sounds, from Android's list or, failing that, from its files; and on a phone without any, a
 * tone Android makes. The chosen sound is asked for by the setting's own address, for which Android
 * keeps a copy that plays without a permission and before the first unlock.
 */
internal class PhoneSound(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null

    private val sounds: Iterator<Uri> =
        sequenceOf(
                { Settings.System.DEFAULT_ALARM_ALERT_URI },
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
            next.setDataSource(context, sound)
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

    private fun playTone() {
        if (volume > 0) tone?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK)
        else tone?.stopTone()
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        tone?.release()
        tone = null
    }

    private fun firstListed(): Uri? =
        try {
            RingtoneManager(context)
                .apply { setType(RingtoneManager.TYPE_ALARM) }
                .run { if (cursor.moveToFirst()) getRingtoneUri(0) else null }
        } catch (_: RuntimeException) {
            null
        }

    private fun firstFile(): Uri? =
        ALARM_SOUNDS.firstNotNullOfOrNull { File(it).listFiles()?.minOrNull() }?.toUri()

    private companion object {
        /** Where Android keeps the phone's own alarm sounds. */
        val ALARM_SOUNDS = listOf("/product/media/audio/alarms", "/system/media/audio/alarms")
    }
}
