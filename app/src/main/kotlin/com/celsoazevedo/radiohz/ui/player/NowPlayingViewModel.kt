package com.celsoazevedo.radiohz.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.TrialAlarm
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.StreamFormat
import com.celsoazevedo.radiohz.ui.components.RecordedSoFar
import com.celsoazevedo.radiohz.ui.components.heartIds
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.playOrPause
import com.celsoazevedo.radiohz.ui.components.recordedSoFar
import com.celsoazevedo.radiohz.ui.components.recordingPosition
import com.celsoazevedo.radiohz.ui.components.recordingPositionNow
import com.celsoazevedo.radiohz.ui.components.seekRecording
import com.celsoazevedo.radiohz.ui.components.skipRecording
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.time.DayOfWeek
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * What Now playing shows (docs/features/player.md): what the player has loaded, as [item], or null
 * when nothing is; its status, song, record button, the stream's format, whether the sleep timer is
 * set and whether it counts through pauses; whether the station is a favourite, null while that is
 * not known or for a saved recording; and the one alarm. The heart adds and removes through the
 * favourite actions.
 */
data class NowPlayingState(
    val item: PlayerItem? = null,
    val status: PlayerStatus = PlayerStatus.Paused,
    val song: SongState = SongState.NotKnownYet,
    val recording: RecordingState = RecordingState.NotKnownYet,
    val streamFormat: StreamFormat? = null,
    val sleepTimerSet: Boolean = false,
    val sleepTimerCountsThroughPauses: Boolean = false,
    val isFavourite: Boolean? = null,
    val alarm: TrialAlarm = TrialAlarm(),
)

/**
 * The logic of Now playing, for the page and for the pane alike. [state] holds the player's values
 * that change rarely; the ticking values, [recorded], [sleepTimerLeft] and a saved recording's
 * [position], are separate flows, read only by the one part that shows each, so nothing else
 * redraws once a second. Its commands go to the player directly; Record and Stop, which ask first,
 * go through the player actions (`LocalPlayerActions`).
 */
class NowPlayingViewModel(
    private val player: RadioPlayer,
    favourites: FavouriteRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    /** Null until the player's state is first read. */
    val state: StateFlow<NowPlayingState?> =
        combine(player.state, favourites.heartIds(), settings.settings.map { it.alarm }) {
                player,
                ids,
                alarm ->
                val stationId = (player.item as? PlayerItem.LiveStation)?.station?.id
                NowPlayingState(
                    item = player.item,
                    status = player.status,
                    song = player.song,
                    recording = player.recording,
                    streamFormat = player.streamFormat,
                    sleepTimerSet = player.sleepTimerSet,
                    sleepTimerCountsThroughPauses = player.sleepTimerCountsThroughPauses,
                    isFavourite = if (stationId == null || ids == null) null else stationId in ids,
                    alarm = alarm,
                )
            }
            .distinctUntilChanged()
            .stateForPage(viewModelScope, null)

    /** The recording in progress, once a second while recording. */
    val recorded: Flow<RecordedSoFar> = player.recordedSoFar()

    /** The sleep timer's time left, in whole seconds, once a second while it counts down. */
    val sleepTimerLeft: Flow<Duration> =
        player.progress.map { it.sleepTimerLeft }.distinctUntilChanged()

    /**
     * The sleep timer's time left, read at once, so that the sheet shows it from its first frame:
     * current while the sleep timer button, under the sheet, collects [sleepTimerLeft].
     */
    fun sleepTimerLeftNow(): Duration = player.progress.value.sleepTimerLeft

    /**
     * The position in [recording], four times a second while it plays, while the player has it
     * loaded: [RadioPlayer.recordingPosition].
     */
    fun position(recording: Recording): Flow<Duration> = player.recordingPosition(recording)

    /** Where [recording] is now, read at once: [RadioPlayer.recordingPositionNow]. */
    fun positionNow(recording: Recording): Duration = player.recordingPositionNow(recording)

    /** The slider let go on [recording]: [RadioPlayer.seekRecording]. */
    fun seekTo(recording: Recording, position: Duration) = player.seekRecording(recording, position)

    /** Back 10 seconds or Forward 10 seconds on [recording]: [RadioPlayer.skipRecording]. */
    fun skip(recording: Recording, by: Duration) = player.skipRecording(recording, by)

    /** Play or Pause, whichever the player offers. During a call Play waits for the call to end. */
    fun playOrPause() = player.playOrPause()

    /** Retry after an error, which is Play: it connects to the station again. */
    fun retry() = player.play()

    /**
     * The length the sleep timer was last started with after a time, in minutes, which its sheet
     * starts with; null until the settings are read.
     */
    val sleepTimerMinutes: StateFlow<Int?> =
        settings.settings
            .map { it.sleepTimerMinutes }
            .distinctUntilChanged()
            .stateForPage(viewModelScope, null)

    /**
     * Sets the sleep timer to [duration], replacing one that runs, or turns it off with null: a
     * timer set at a time, which [countsThroughPauses], or Turn off.
     */
    fun setSleepTimer(duration: Duration?, countsThroughPauses: Boolean = false) =
        player.setSleepTimer(duration, countsThroughPauses)

    /**
     * Sets the sleep timer to run for [minutes], replacing one that runs, and keeps the length for
     * the sheet to start with next time.
     */
    fun setSleepTimerAfter(minutes: Int) {
        player.setSleepTimer(minutes.minutes)
        // The timer is set whatever the write does: a failure loses only the length kept for next
        // time, which is not worth a message.
        launchWrite(onFailure = {}) { settings.update { it.copy(sleepTimerMinutes = minutes) } }
    }

    /** Adds [time] to the sleep timer that runs: +5, +15 or +30 minutes in its sheet. */
    fun extendSleepTimer(time: Duration) = player.extendSleepTimer(time)

    /**
     * Sets the one alarm to play [stationId] at [hour]:[minute] on [days], or once when [days] is
     * empty, replacing the alarm set before; the playback graph sets Android's alarm clock for it.
     */
    fun setAlarm(stationId: String, hour: Int, minute: Int, days: Set<DayOfWeek>) =
        launchWrite(onFailure = {}) {
            settings.update {
                it.copy(
                    alarm = TrialAlarm(true, stationId, hour, minute, days, snoozedUntil = null),
                )
            }
        }

    /** Turns the alarm off, and a snooze with it. */
    fun turnOffAlarm() =
        launchWrite(onFailure = {}) {
            settings.update { it.copy(alarm = it.alarm.copy(on = false, snoozedUntil = null)) }
        }
}
