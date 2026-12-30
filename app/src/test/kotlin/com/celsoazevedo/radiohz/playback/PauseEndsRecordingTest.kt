package com.celsoazevedo.radiohz.playback

import android.content.Intent
import android.media.AudioManager
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Station
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, ending a recording, against the recorder seam's fake: with Continue after a
 * pause off, the default, the user's pause, from the app or the media session, and another app
 * taking audio focus for good end the recording as Stop does, without asking; a call does not. With
 * it on, Pause holds the recording, and switching it off while the user's pause holds one ends it.
 * A dropped connection and a short loss of the network keep the recording either way
 * (`RecordingAndSleepTimerTest`); a long loss of the network is `NetworkWaitEndsRecordingTest`'s.
 */
@RunWith(AndroidJUnit4::class)
class PauseEndsRecordingTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val recorder = rig.recorder
    private val live = repeated(fixture("lc.aac"), 20)
    private lateinit var station: Station

    @After fun tearDown() = rig.close()

    @Test
    fun byDefaultPauseEndsTheRecordingAndPlayStartsNone() {
        startRecording()

        player.pause()

        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(RecordingState.Available, player.state.value.recording)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals("Play started a recording", listOf("stop"), callsSinceStart())
        assertEquals(RecordingState.Available, player.state.value.recording)
    }

    /**
     * The session's Pause: the notification's, a headset's or a Bluetooth device's button, and the
     * system's media controls all reach the player through it.
     */
    @Test
    fun byDefaultTheSessionsPauseEndsTheRecording() {
        val session =
            SessionPlayer(rig.context, player, rig.artwork, rig.scope, { it }) { _, _ -> "" }
        startRecording()

        session.pause()

        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(RecordingState.Available, player.state.value.recording)
    }

    @Test
    fun byDefaultAnotherAppTakingAudioFocusForGoodEndsTheRecording() {
        startRecording()

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS)

        rig.runUntilStatus(PlayerStatus.Paused)
        rig.runUntil { player.state.value.recording == RecordingState.Available }
        assertEquals(listOf("stop"), callsSinceStart())
    }

    /** Headphones unplugged pause as the user's Pause does, and so end it too. */
    @Test
    fun byDefaultUnpluggingHeadphonesEndsTheRecording() {
        startRecording()

        rig.context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))

        rig.runUntilStatus(PlayerStatus.Paused)
        rig.runUntil { player.state.value.recording == RecordingState.Available }
        assertEquals(listOf("stop"), callsSinceStart())
    }

    /** A call comes back by itself: the same recording goes on. */
    @Test
    fun aCallDoesNotEndTheRecording() {
        startRecording()

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rig.runUntilStatus(PlayerStatus.Paused)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_GAIN)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(emptyList<String>(), callsSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    @Test
    fun withContinueAfterAPausePauseHoldsTheRecordingAndPlayGoesOnWithIt() {
        rig.continueAfterPause(true)
        startRecording()

        player.pause()
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(emptyList<String>(), callsSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** Switched off while the user's pause holds a recording: it ends then, as Pause would. */
    @Test
    fun switchingContinueAfterAPauseOffWhilePausedEndsTheRecording() {
        rig.continueAfterPause(true)
        startRecording()
        player.pause()

        rig.continueAfterPause(false)

        rig.runUntil { player.state.value.recording == RecordingState.Available }
        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(PlayerStatus.Paused, player.state.value.status)
    }

    /** Switched off while playing or held by a call: the recording goes on until a pause. */
    @Test
    fun switchingContinueAfterAPauseOffWhilePlayingOrInACallKeepsTheRecording() {
        rig.continueAfterPause(true)
        startRecording()

        rig.continueAfterPause(false)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rig.runUntilStatus(PlayerStatus.Paused)
        rig.continueAfterPause(true)
        rig.continueAfterPause(false)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_GAIN)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(emptyList<String>(), callsSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** What the player asked of the recorder since it started the recording. */
    private fun callsSinceStart(): List<String> =
        recorder.calls.dropWhile { !it.startsWith("start") }.drop(1)

    private fun startRecording() {
        station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.runUntil { player.state.value.recording == RecordingState.InProgress }
    }
}
