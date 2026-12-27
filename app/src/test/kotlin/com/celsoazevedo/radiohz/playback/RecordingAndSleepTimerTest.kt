package com.celsoazevedo.radiohz.playback

import android.media.AudioManager
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.recording.RecordingProgress
import com.celsoazevedo.radiohz.testing.DebugLogLines
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.launch
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The player's side of recording, against the recorder seam's fake: the record button, the recorded
 * time and size, and every row of docs/playback.md, ending a recording, that the player carries
 * out. Then docs/playback.md, sleep timer.
 */
@RunWith(AndroidJUnit4::class)
class RecordingAndSleepTimerTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule val log = DebugLogLines()

    private val rig = PlayerRig()
    private val player = rig.player
    private val recorder = rig.recorder
    private val live = repeated(fixture("lc.aac"), 20)
    private lateinit var station: Station

    @After fun tearDown() = rig.close()

    /** The player interface: the record button's four states come from the recorder. */
    @Test
    fun theRecordButtonFollowsTheRecorder() {
        playStation()

        RecordingState.entries.forEach { state ->
            recorder.state.value = state
            rig.runUntil { player.state.value.recording == state }
        }
    }

    @Test
    fun recordingStartsOnlyOnceTheFormatCanBeRecorded() {
        playStation()

        player.startRecording()
        recorder.state.value = RecordingState.UnsupportedFormat
        player.startRecording()
        recorder.state.value = RecordingState.Available
        player.startRecording()

        assertEquals(listOf("stop", "newStream", "start ${station.id}"), recorder.calls)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /**
     * Player settings, audio offload and capture: offload is allowed, and Record and Stop change
     * nothing the player does: the track is not selected again and offload stays allowed.
     */
    @Test
    fun recordAndStopLeaveOffloadOnAndTheTrackSelectionAsItIs() {
        playStation()
        rig.runUntilMedia3HasHandledItsCommands()
        val enabled = mutableListOf<Long>()
        rig.exo.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onAudioEnabled(
                    eventTime: AnalyticsListener.EventTime,
                    decoderCounters: DecoderCounters,
                ) {
                    enabled += eventTime.realtimeMs
                }
            },
        )
        assertTrue("Allowed at the connection", offloadAllowed())

        recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.runUntilMedia3HasHandledItsCommands()
        assertTrue("Allowed while recording", offloadAllowed())
        player.stopRecording()
        rig.runUntilMedia3HasHandledItsCommands()

        assertTrue("Allowed after the recording", offloadAllowed())
        assertEquals("The track not selected again", emptyList<Long>(), enabled)
        assertEquals(listOf("start ${station.id}", "stop"), recorder.calls.takeLast(2))
    }

    /**
     * The player interface: the recorded time and size follow the recorder, which writes once a
     * second, while something shows them.
     */
    @Test
    fun theRecordedTimeAndSizeFollowTheRecorder() {
        startRecording()
        rig.watchProgress()

        recorder.progress.value = RecordingProgress(12.seconds, 120_000)
        rig.runUntil { player.progress.value.recorded == 12.seconds }

        assertEquals(120_000L, player.progress.value.recordedBytes)
    }

    /**
     * The player interface: nothing ticks for a screen that is not there, and the recorded time and
     * size are right the moment one shows them. The player waits for the network, so that Media3,
     * whose events reach the player when its threads get to them, does nothing, and nothing but a
     * tick could change them.
     */
    @Test
    fun theRecordedTimeIsCurrentTheMomentItIsShown() {
        waitForTheNetwork()
        recorder.state.value = RecordingState.InProgress
        rig.runUntil { player.state.value.recording == RecordingState.InProgress }
        recorder.progress.value = RecordingProgress(12.seconds, 120_000)
        rig.passTime(10 * TICK_MS)
        assertEquals("Nothing shows it", Duration.ZERO, player.progress.value.recorded)

        val shown = mutableListOf<PlayerProgress>()
        rig.scope.launch { player.progress.collect { shown += it } }

        assertEquals(PlayerProgress(recorded = 12.seconds, recordedBytes = 120_000), shown.last())
    }

    /** Ending a recording: playing the station being recorded does not end it. */
    @Test
    fun playingTheStationBeingRecordedKeepsTheRecording() {
        // Held by the pause, which would otherwise have ended it.
        rig.continueAfterPause(true)
        startRecording()
        player.pause()

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertFalse(stoppedSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** Ending a recording: playing another station stops it and keeps the file, then plays. */
    @Test
    fun playingAnotherStationStopsTheRecordingFirst() {
        startRecording()
        val other = rig.station("/other.aac", id = "0a1b2c3d-0000-4000-8000-000000000002")
        rig.server.answer("/other.aac", audio(live))

        player.playStation(other.id)
        rig.runUntil { player.state.value.item == PlayerItem.LiveStation(other) }

        assertEquals(listOf("stop", "newStream"), recorder.calls.takeLast(2))
        assertEquals(RecordingState.NotKnownYet, player.state.value.recording)
    }

    /** Ending a recording: Stop stops it and keeps the file. */
    @Test
    fun stopStopsTheRecording() {
        startRecording()

        player.stopRecording()

        assertEquals("stop", recorder.calls.last())
        assertEquals(RecordingState.Available, player.state.value.recording)
        assertEquals(PlayerStatus.Playing, player.state.value.status)
    }

    /** Ending a recording: Exit, and Close in the notification, stop it and keep the file. */
    @Test
    fun exitStopsTheRecording() {
        startRecording()

        player.exit()

        assertEquals("stop", recorder.calls.last())
    }

    /**
     * Ending a recording: the media session's Stop, when the paused notification is swiped away.
     */
    @Test
    fun theSessionsStopStopsTheRecording() {
        // Held by the pause, which would otherwise have ended it before the Stop.
        rig.continueAfterPause(true)
        startRecording()
        player.pause()

        player.stop()

        assertEquals("stop", recorder.calls.last())
        assertEquals(PlayerState(), player.state.value)
    }

    /** Ending a recording: with Continue after a pause on, Pause holds it; Play goes on with it. */
    @Test
    fun pauseKeepsTheRecording() {
        rig.continueAfterPause(true)
        startRecording()

        player.pause()
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)

        assertFalse(stoppedSinceStart())
    }

    /**
     * Ending a recording: a dropped connection or a short loss of the network pauses it, with
     * Continue after a pause off, as by default.
     */
    @Test
    fun reconnectingAndWaitingForTheNetworkKeepTheRecording() {
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2)) else audio(live)
        }
        startRecording(answered = true)
        rig.runUntilStopped(1)
        rig.online.value = false
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)

        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)

        assertFalse(stoppedSinceStart())
    }

    /** Ending a recording: the stream failing for 2 minutes, then the error state, stops it. */
    @Test
    fun theErrorStateStopsTheRecording() {
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        startRecording(answered = true)
        rig.runUntilStopped(1)

        rig.passTime(GIVE_UP_AFTER_MS)

        assertEquals(PlayerStatus.Error, player.state.value.status)
        assertEquals("stop", recorder.calls.last())
    }

    /** Sleep timer: the button shows the time left, which changes once a second. */
    @Test
    fun theSleepTimerCountsDownOnceASecond() {
        playStation()
        rig.watchProgress()

        player.setSleepTimer(15.minutes)

        assertTrue(player.state.value.sleepTimerSet)
        assertEquals(15.minutes, left())
        rig.passTime(TICK_MS)
        assertEquals(15.minutes - 1.seconds, left())
        rig.passTime(TICK_MS - 1)
        assertEquals(15.minutes - 1.seconds, left())
        rig.passTime(1)
        assertEquals(15.minutes - 2.seconds, left())
    }

    /**
     * Sleep timer: its time left ticks only while something shows it, and is right the moment
     * something does. It counts down while the player waits for the network, so that Media3, whose
     * events reach the player when its threads get to them, does nothing, and nothing but a tick
     * could change it. Its end has a timer of its own, which runs whether or not anything shows it
     * ([whenTheSleepTimerEndsPlaybackAndTheRecordingStop]).
     */
    @Test
    fun theSleepTimerTicksOnlyWhileShown() {
        waitForTheNetwork()
        player.setSleepTimer(15.minutes)
        rig.passTime(10 * TICK_MS)
        assertEquals("Nothing shows it", 15.minutes, left())

        val shown = mutableListOf<Duration>()
        val screen = rig.scope.launch { player.progress.collect { shown += it.sleepTimerLeft } }
        assertEquals("At once", 15.minutes - 10.seconds, shown.last())
        rig.passTime(TICK_MS)
        assertEquals(15.minutes - 11.seconds, shown.last())

        screen.cancel()
        rig.passTime(10 * TICK_MS)
        assertEquals("Nothing shows it again", 15.minutes - 11.seconds, left())
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
    }

    /** Sleep timer: a paused player holds the time left. */
    @Test
    fun theSleepTimerHoldsWhilePaused() {
        playStation()
        rig.watchProgress()
        player.setSleepTimer(30.minutes)
        rig.passTime(60 * TICK_MS)

        player.pause()
        rig.passTime(10.minutes.inWholeMilliseconds)
        assertEquals(29.minutes, left())

        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(60 * TICK_MS)
        assertEquals(28.minutes, left())
    }

    /** Sleep timer: the error state holds the time left; Retry counts it down again. */
    @Test
    fun theSleepTimerHoldsInTheErrorState() {
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        playStation(answered = true)
        player.setSleepTimer(30.minutes)
        rig.runUntilStopped(1)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(PlayerStatus.Error, player.state.value.status)
        val held = left()

        rig.passTime(10.minutes.inWholeMilliseconds)

        assertEquals(held, left())
        assertTrue(player.state.value.sleepTimerSet)
    }

    /** Sleep timer: it counts down while the player reconnects, as it tries to play. */
    @Test
    fun theSleepTimerCountsWhileReconnecting() {
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        playStation(answered = true)
        rig.watchProgress()
        rig.runUntilStopped(1)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        player.setSleepTimer(30.minutes)

        rig.passTime(30.seconds.inWholeMilliseconds)

        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        assertEquals("Held while reconnecting", 29.minutes + 30.seconds, left())
    }

    /** Sleep timer: when it ends, playback stops and the recording ends, keeping the file. */
    @Test
    fun whenTheSleepTimerEndsPlaybackAndTheRecordingStop() {
        startRecording()
        player.setSleepTimer(15.minutes)

        rig.passTime(15.minutes.inWholeMilliseconds - 1)
        assertEquals(PlayerStatus.Playing, player.state.value.status)
        rig.passTime(1)

        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
        assertEquals(Duration.ZERO, left())
        assertEquals("stop", recorder.calls.last())
    }

    /**
     * Sleep timer: it counts while the player waits for the network, when nothing keeps the phone
     * awake, and its timers stop while the phone sleeps. Once the network returns it ends on time
     * by the clock, here 5 minutes later after 10 minutes asleep.
     */
    @Test
    fun theSleepTimerEndsOnTimeAfterThePhoneSleptWaitingForTheNetwork() {
        waitForTheNetwork()
        player.setSleepTimer(15.minutes)

        rig.timers.sleep(10.minutes.inWholeMilliseconds)
        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(5.minutes.inWholeMilliseconds - 1)
        assertEquals(PlayerStatus.Playing, player.state.value.status)
        rig.passTime(1)

        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
    }

    /** Sleep timer: an end that passed while the phone slept comes as the network returns. */
    @Test
    fun theSleepTimerEndsAtOnceWhenItsEndPassedWhileThePhoneSlept() {
        waitForTheNetwork()
        player.setSleepTimer(15.minutes)

        rig.timers.sleep(20.minutes.inWholeMilliseconds)
        rig.online.value = true
        rig.passTime(0)

        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
    }

    /**
     * Sleep timer: another station chosen keeps it counting from where it was, and its end pauses
     * that station. Both wait for the network, so that Media3 does nothing.
     */
    @Test
    fun theSleepTimerGoesOnAcrossAChangeOfStation() {
        waitForTheNetwork()
        player.setSleepTimer(15.minutes)
        rig.passTime(5.minutes.inWholeMilliseconds)

        val other = rig.station("/other.aac", id = "0a1b2c3d-0000-4000-8000-000000000002")
        player.playStation(other.id)
        rig.runUntil { player.state.value.item == PlayerItem.LiveStation(other) }
        rig.runUntilMedia3HasHandledItsCommands()

        assertTrue("The change of station turned the timer off", player.state.value.sleepTimerSet)
        assertEquals(10.minutes, left())
        rig.passTime(10.minutes.inWholeMilliseconds)
        assertEquals(PlayerItem.LiveStation(other), player.state.value.item)
        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
    }

    @Test
    fun theSleepTimerCanBeTurnedOff() {
        playStation()
        player.setSleepTimer(45.minutes)

        player.setSleepTimer(null)
        rig.passTime(45.minutes.inWholeMilliseconds)

        assertFalse(player.state.value.sleepTimerSet)
        assertEquals(Duration.ZERO, left())
        assertEquals(PlayerStatus.Playing, player.state.value.status)
    }

    /** Sleep timer: a timer set while one runs replaces it. */
    @Test
    fun aTimerSetReplacesTheOneRunning() {
        playStation()
        player.setSleepTimer(45.minutes)
        rig.passTime(5.minutes.inWholeMilliseconds)

        player.setSleepTimer(15.minutes)

        assertEquals(15.minutes, left())
        rig.passTime(15.minutes.inWholeMilliseconds)
        assertEquals(PlayerStatus.Paused, player.state.value.status)
    }

    /**
     * Sleep timer: adding time extends the same timer, which goes on counting, and ends that much
     * later.
     */
    @Test
    fun addingTimeExtendsTheTimer() {
        playStation()
        rig.watchProgress()
        player.setSleepTimer(15.minutes)
        rig.passTime(1.minutes.inWholeMilliseconds + 500)

        player.extendSleepTimer(5.minutes)

        assertEquals("13:59.5 and 5 minutes, rounded up", 19.minutes, left())
        rig.passTime(500)
        assertEquals(18.minutes + 59.seconds, left())
        rig.passTime(TICK_MS - 1)
        assertEquals("It ticks on the whole second", 18.minutes + 59.seconds, left())
        rig.passTime(1)
        assertEquals(18.minutes + 58.seconds, left())
        rig.passTime((18.minutes + 58.seconds).inWholeMilliseconds - 1)
        assertEquals(PlayerStatus.Playing, player.state.value.status)
        rig.passTime(1)
        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
    }

    /**
     * docs/features/settings-and-menu.md, the debug log: the sleep timer set, extended, ended with
     * what it stopped, and cleared.
     */
    @Test
    fun theSleepTimerGoesInTheDebugLog() {
        log.on()
        playStation()

        player.setSleepTimer(15.minutes)
        rig.passTime(1.minutes.inWholeMilliseconds)
        player.extendSleepTimer(5.minutes)
        rig.passTime(19.minutes.inWholeMilliseconds)
        player.setSleepTimer(30.minutes, countsThroughPauses = true)
        player.setSleepTimer(null)
        player.setSleepTimer(null)

        assertEquals(
            listOf(
                "sleep timer: set for 15m",
                "sleep timer: extended by 5m, 19m left",
                "sleep timer: ended, stopping playback and any recording",
                "sleep timer: set for 30m, counting through pauses",
                "sleep timer: cleared",
            ),
            log.lines("sleep timer: "),
        )
    }

    @Test
    fun whileTheDebugLogIsOffTheSleepTimerLogsNothing() {
        playStation()

        player.setSleepTimer(15.minutes)
        player.setSleepTimer(null)

        assertEquals(emptyList<String>(), log.lines("sleep timer: "))
    }

    /** Sleep timer: time added while paused is held with the rest, and counts once playing. */
    @Test
    fun timeAddedWhilePausedIsHeld() {
        playStation()
        rig.watchProgress()
        player.setSleepTimer(15.minutes)
        rig.passTime(1.minutes.inWholeMilliseconds)
        player.pause()

        player.extendSleepTimer(15.minutes)
        rig.passTime(10.minutes.inWholeMilliseconds)

        assertEquals(29.minutes, left())
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(60 * TICK_MS)
        assertEquals(28.minutes, left())
    }

    /**
     * Sleep timer: one set at a time counts through a pause, and ends at its time, not 10 minutes
     * later.
     */
    @Test
    fun aTimerSetAtATimeCountsThroughAPause() {
        playStation()
        rig.watchProgress()
        player.setSleepTimer(30.minutes, countsThroughPauses = true)
        assertTrue(player.state.value.sleepTimerCountsThroughPauses)
        rig.passTime(1.minutes.inWholeMilliseconds)

        player.pause()
        rig.passTime(10.minutes.inWholeMilliseconds)
        assertEquals(19.minutes, left())
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(19.minutes.inWholeMilliseconds - 1)
        assertEquals(PlayerStatus.Playing, player.state.value.status)
        rig.passTime(1)

        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
        assertFalse(player.state.value.sleepTimerCountsThroughPauses)
    }

    /** Sleep timer: one set at a time that ends while playing stops playback and the recording. */
    @Test
    fun aTimerSetAtATimeThatEndsWhilePlayingStopsPlayback() {
        startRecording()
        player.setSleepTimer(15.minutes, countsThroughPauses = true)

        rig.passTime(15.minutes.inWholeMilliseconds)

        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.wantsToPlay.value)
        assertFalse(player.state.value.sleepTimerSet)
        assertEquals("stop", recorder.calls.last())
    }

    /**
     * Sleep timer: one set at a time that ends while paused only turns off; the paused recording
     * stays, and Play goes on with it.
     */
    @Test
    fun aTimerSetAtATimeThatEndsWhilePausedLeavesThePlayerPaused() {
        // Held by the pause, which would otherwise have ended it.
        rig.continueAfterPause(true)
        startRecording()
        player.setSleepTimer(15.minutes, countsThroughPauses = true)
        player.pause()

        rig.passTime(15.minutes.inWholeMilliseconds)

        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
        assertEquals(Duration.ZERO, left())
        assertFalse(stoppedSinceStart())
    }

    /** Sleep timer: one set at a time that ends in the error state leaves the error showing. */
    @Test
    fun aTimerSetAtATimeThatEndsInTheErrorStateLeavesTheError() {
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        playStation(answered = true)
        player.setSleepTimer(30.minutes, countsThroughPauses = true)
        rig.runUntilStopped(1)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(PlayerStatus.Error, player.state.value.status)

        rig.passTime(30.minutes.inWholeMilliseconds)

        assertEquals(PlayerStatus.Error, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
    }

    /**
     * Sleep timer: one set at a time that ends during a call stops playback, so that it does not
     * play once the call ends.
     */
    @Test
    fun aTimerSetAtATimeThatEndsDuringACallStopsPlayback() {
        playStation()
        player.setSleepTimer(15.minutes, countsThroughPauses = true)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rig.runUntilStatus(PlayerStatus.Paused)
        assertTrue(player.wantsToPlay.value)

        rig.passTime(15.minutes.inWholeMilliseconds)

        assertFalse(player.wantsToPlay.value)
        assertFalse(player.state.value.sleepTimerSet)
    }

    /**
     * Sleep timer: time added to one set at a time while paused moves its end, and it goes on
     * counting through the pause.
     */
    @Test
    fun timeAddedToATimerSetAtATimeWhilePausedMovesItsEnd() {
        playStation()
        player.setSleepTimer(15.minutes, countsThroughPauses = true)
        player.pause()

        player.extendSleepTimer(15.minutes)
        rig.passTime(30.minutes.inWholeMilliseconds - 1)
        assertTrue(player.state.value.sleepTimerSet)
        assertTrue(player.state.value.sleepTimerCountsThroughPauses)
        rig.passTime(1)

        assertFalse(player.state.value.sleepTimerSet)
        assertEquals(PlayerStatus.Paused, player.state.value.status)
    }

    /**
     * Sleep timer: paused, nothing keeps the phone awake, and its timers stop while it sleeps. The
     * end of one set at a time that passed then, paused, only turns it off, and does not stop the
     * playback that Play starts later.
     */
    @Test
    fun anEndThatPassedWhilePausedAndAsleepDoesNotStopPlayLater() {
        playStation()
        player.setSleepTimer(15.minutes, countsThroughPauses = true)
        player.pause()

        rig.timers.sleep(20.minutes.inWholeMilliseconds)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(TICK_MS)

        assertEquals(PlayerStatus.Playing, player.state.value.status)
        assertFalse(player.state.value.sleepTimerSet)
    }

    /**
     * Sleep timer: a screen that opens after the end of one set at a time passed while paused and
     * asleep finds it off.
     */
    @Test
    fun aScreenThatOpensFindsATimerWhoseEndPassedWhilePausedAndAsleepOff() {
        playStation()
        player.setSleepTimer(15.minutes, countsThroughPauses = true)
        player.pause()
        rig.runUntilMedia3HasHandledItsCommands()
        rig.passTime(0)
        rig.timers.sleep(20.minutes.inWholeMilliseconds)
        rig.passTime(0)
        assertTrue("Android's timers slept", player.state.value.sleepTimerSet)

        rig.watchProgress()
        rig.passTime(0)

        assertFalse(player.state.value.sleepTimerSet)
        assertEquals(Duration.ZERO, left())
        assertEquals(PlayerStatus.Paused, player.state.value.status)
    }

    /** Sleep timer: a timer set after a length replaces one set at a time, and holds as usual. */
    @Test
    fun aTimerSetAfterALengthReplacesOneSetAtATime() {
        playStation()
        rig.watchProgress()
        player.setSleepTimer(15.minutes, countsThroughPauses = true)

        player.setSleepTimer(30.minutes)
        player.pause()
        rig.passTime(10.minutes.inWholeMilliseconds)

        assertFalse(player.state.value.sleepTimerCountsThroughPauses)
        assertEquals(30.minutes, left())
    }

    /** Sleep timer: adding time to a timer that is off sets none. */
    @Test
    fun addingTimeToNoTimerSetsNone() {
        playStation()

        player.extendSleepTimer(5.minutes)

        assertFalse(player.state.value.sleepTimerSet)
        assertEquals(Duration.ZERO, left())
    }

    /** Sleep timer: it runs 24 hours at most, however it is set or extended. */
    @Test
    fun theTimerRunsTwentyFourHoursAtMost() {
        playStation()
        player.pause()

        player.setSleepTimer(25.hours)
        assertEquals(24.hours, left())

        player.setSleepTimer(23.hours + 50.minutes)
        player.extendSleepTimer(30.minutes)
        assertEquals(24.hours, left())
        assertEquals(LONGEST_SLEEP_TIMER, left())
    }

    private fun left() = player.progress.value.sleepTimerLeft

    private fun offloadAllowed() =
        rig.exo.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode ==
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED

    /** Whether the player stopped the recording after starting it. */
    private fun stoppedSinceStart() = "stop" in recorder.calls.dropWhile { !it.startsWith("start") }

    /** Plays a station at /live.aac, which streams [live] unless the test [answered] it already. */
    private fun playStation(answered: Boolean = false) {
        station = rig.station("/live.aac")
        if (!answered) rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /**
     * Plays a station at /live.aac, which streams [live], with the phone offline: it waits. Returns
     * once Media3 has handled what the player asked of it, stopping, whose answer comes from
     * Media3's playback thread and brings the player's state and progress up to date: after this,
     * nothing but what the test does changes them.
     */
    private fun waitForTheNetwork() {
        station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(live))
        rig.online.value = false
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.runUntilMedia3HasHandledItsCommands()
    }

    private fun startRecording(answered: Boolean = false) {
        playStation(answered)
        recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.runUntil { player.state.value.recording == RecordingState.InProgress }
    }
}
