package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.playback.cast.CastOutput
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.flow.StateFlow

/**
 * The longest the sleep timer runs: [RadioPlayer.setSleepTimer] and [RadioPlayer.extendSleepTimer]
 * set no more (docs/playback.md, sleep timer).
 */
val LONGEST_SLEEP_TIMER: Duration = 24.hours

/**
 * The player's interface to the screens (docs/playback.md). Its commands are called on the main
 * thread. Commands return at once; their effect shows in [state] and [progress]. Asking before a
 * recording ends is the screens' job: they check [PlayerState.wouldEndRecording] first. [pause]
 * never asks, and decides itself what it does to a recording. While the row of a station or
 * recording chosen is read, what is loaded stays as it was, and the last choice wins
 * (docs/playback.md, the player interface). The notification and the media session drive the same
 * player from inside the playback service.
 *
 * Screens and view models read the narrowest part they need, for example `state.map { it.item
 * }.distinctUntilChanged()`, and read [progress] only where a ticking value is shown
 * (docs/architecture.md, layers and data flow).
 */
interface RadioPlayer {
    /** The values that change rarely. */
    val state: StateFlow<PlayerState>

    /**
     * The values that tick, while something collects them: four times a second while a saved
     * recording plays, once a second while recording or while the sleep timer counts down; while
     * paused, only a sleep timer set at a time. A collector gets the current values at once.
     */
    val progress: StateFlow<PlayerProgress>

    /**
     * Messages not yet shown. Each is kept in the settings store until a screen has shown it and
     * called [messageShown], so one that arrives while no screen is open, even if the process then
     * ends, shows the next time the app is on screen.
     */
    val messages: StateFlow<Set<PlayerMessage>>

    /** Playing on a Cast device instead of the phone. */
    val cast: CastOutput

    /** Removes [message] from [messages] once a screen has shown it. */
    fun messageShown(message: PlayerMessage)

    /**
     * Plays the stored station with [stationId]. On the station already loaded this is [play] and a
     * recording continues; on any other station a recording is stopped and kept first.
     */
    fun playStation(stationId: String)

    /**
     * Plays the saved recording with [recordingId]; a recording in progress is stopped and kept.
     */
    fun playRecording(recordingId: Long)

    /** Play, or Retry after an error: a station reconnects to the live stream. */
    fun play()

    /**
     * Pause: a station stops loading, and a recording ends, keeping its file, unless Settings'
     * Continue after a pause is on, when it waits for Play (docs/playback.md, ending a recording).
     */
    fun pause()

    /** Moves a saved recording to [position]. */
    fun seekTo(position: Duration)

    /**
     * Starts recording the station that is playing, once [PlayerState.recording] is available. If
     * it cannot start, [PlayerMessage.RecordingNotStarted] says so.
     */
    fun startRecording()

    /** Stops the recording and keeps the file. */
    fun stopRecording()

    /**
     * Sets the sleep timer to [duration], at most [LONGEST_SLEEP_TIMER], replacing a timer that is
     * set, or turns it off with null. It counts down except while paused, in a call or in the error
     * state, or, with [countsThroughPauses], as a timer set at a time does, through those too
     * (docs/playback.md, sleep timer).
     */
    fun setSleepTimer(duration: Duration?, countsThroughPauses: Boolean = false)

    /**
     * Adds [time] to the sleep timer's time left, up to [LONGEST_SLEEP_TIMER]: the same timer,
     * which goes on counting or holding as it was, and through pauses if it did. Nothing while it
     * is off.
     */
    fun extendSleepTimer(time: Duration)

    /**
     * Exit: stops playback and any recording (keeping the file), removes the notification and
     * closes the app's screens.
     */
    fun exit()

    /** Deletes a saved recording's file and its row; stops it first if it is playing. */
    suspend fun deleteRecording(recordingId: Long)

    /**
     * Drops the rows of recordings whose file is gone from storage that can be reached, keeping
     * those on storage that cannot, and recovers a recording left in progress on storage that can
     * be reached again (docs/playback.md, recovery and missing files).
     */
    suspend fun removeMissingRecordings()

    /**
     * Forgets which stations change their format, so that their recordings are converted from the
     * start, and how often the user was told of a station's conversion (docs/playback.md,
     * conversion): for Delete history, since that says which stations were recorded. A recording in
     * progress goes on as it is.
     */
    suspend fun forgetStationConversions()

    /** Where recordings are saved now, its free space, and which storage can be reached. */
    suspend fun recordingStorage(): RecordingStorage

    /**
     * Takes the folder at [tree], chosen with the system's folder picker, for recordings, and
     * returns true; a folder that is not on the phone, an SD card or a USB drive is refused with
     * false (docs/playback.md, where files go). The setting is the caller's to write.
     */
    suspend fun chooseRecordingFolder(tree: String): Boolean

    /**
     * The formats this phone can convert recordings to, in the order Opus, AAC, FLAC: those it has
     * an encoder for (docs/playback.md, conversion). Settings offers only these.
     */
    suspend fun convertedFormats(): List<ConvertedFormat>
}
