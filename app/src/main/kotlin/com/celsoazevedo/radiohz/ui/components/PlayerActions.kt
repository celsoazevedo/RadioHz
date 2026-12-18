package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.label
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The player's commands that start or end a recording: playing a station, playing a saved
 * recording, Exit, Record and Stop. Playing and Exit ask first with [EndRecordingDialog] when
 * `PlayerState.wouldEndRecording` says they would end the recording in progress (docs/playback.md,
 * ending a recording), and otherwise act at once. Record and Stop always ask first ("Start
 * recording?", and Stop with [EndRecordingDialog]), and the recording starts or stops when the user
 * confirms. The frame provides one through [LocalPlayerActions], with the one dialog; every screen
 * that plays something, records or stops a recording, and the app menu's Exit, goes through it.
 * Call it from the main thread, as from a click: the player's commands run there.
 */
class PlayerActions
internal constructor(
    private val player: RadioPlayer,
    private val ask: (PendingAction) -> Unit,
) {
    /** Plays the stored station with [stationId], asking first if a recording would end. */
    fun playStation(stationId: String) = run(PendingAction.PlayStation(stationId))

    /** Plays the saved recording with [recordingId], asking first if a recording would end. */
    fun playRecording(recordingId: Long) = run(PendingAction.PlayRecording(recordingId))

    /** Exit, asking first if a recording would end. */
    fun exit() = run(PendingAction.Exit)

    /**
     * Record: asks whether to start recording the station loaded. Nothing is asked unless Record
     * can start, as the question goes unasked once it cannot.
     */
    fun record() {
        loadedStationId()?.let { ask(PendingAction.StartRecording(it)) }
    }

    /** Stop: asks whether to stop the recording in progress; nothing while there is none. */
    fun stopRecording() {
        loadedStationId()?.let { ask(PendingAction.StopRecording(it)) }
    }

    private fun loadedStationId(): String? = player.state.value.liveStationId

    private fun run(action: PendingAction) {
        if (action.asks(player.state.value, recordingOn = true)) ask(action)
        else action.runOn(player)
    }
}

/** The player actions the frame provides; see [ProvidePlayerActions]. */
val LocalPlayerActions =
    staticCompositionLocalOf<PlayerActions> { error("The app frame provides the player actions") }

/**
 * The live station the player has loaded, by its [stationId], while it has sound from it, its
 * status playing, or while it is [loading] ([PlayerStatus.loading]). The playing icon of that
 * station moves while it has sound and shows the loading ring while it loads ([PlayingIcon]).
 */
data class StationActivity(val stationId: String, val loading: Boolean)

/**
 * A state of the [StationActivity] of the live station the player has loaded; null while it is
 * paused or failed, while a saved recording plays and while nothing is loaded. A state the frame
 * provides, which only the playing icon reads, so a change of it composes nothing else. None
 * without the frame, so the icon is still.
 */
val LocalStationActivity =
    staticCompositionLocalOf<State<StationActivity?>> { mutableStateOf(null) }

/** [LocalStationActivity]'s answer for this state. */
private val PlayerState.stationActivity: StationActivity?
    get() = liveStationId?.let { id ->
        when {
            status == PlayerStatus.Playing -> StationActivity(id, loading = false)
            status.loading -> StationActivity(id, loading = true)
            else -> null
        }
    }

/**
 * Provides [PlayerActions] for [player] to [content] through [LocalPlayerActions], and what it does
 * with the live station it has loaded through [LocalStationActivity], and shows the question asked
 * before a recording starts or ends. The action waiting for an answer is saved, so the question is
 * still there after the screen is rotated while its reason stands. [recordingOn] is Settings'
 * Recording switch: switched off, Record's question goes. [recordingLimit] is Settings' Recording
 * limit, which Record's question names when one is set. The frame calls this once around the whole
 * app; a test of a screen alone calls it around the screen.
 */
@Composable
fun ProvidePlayerActions(
    player: RadioPlayer,
    recordingOn: Boolean = true,
    recordingLimit: RecordingLimit = RecordingLimit.NoLimit,
    content: @Composable () -> Unit,
) {
    val pending =
        rememberSaveable(stateSaver = PendingSaver) { mutableStateOf<PendingAction?>(null) }
    val actions = remember(player, pending) { PlayerActions(player) { pending.value = it } }
    // The state itself is provided, never its value, so that only what reads it composes again.
    // It starts from the player's state as it is, so the first frame shows it.
    val first = remember(player) { player.state.value.stationActivity }
    val activity =
        remember(player) { player.state.map { it.stationActivity }.distinctUntilChanged() }
            .collectAsStateWithLifecycle(first)
    CompositionLocalProvider(
        LocalPlayerActions provides actions,
        LocalStationActivity provides activity,
        content = content,
    )
    RecordingQuestion(player, recordingOn, recordingLimit, pending)
}

/**
 * The question for the action in [pending], while there is one and its reason stands
 * ([PendingAction.asks]). Once it does not, the action is dropped unasked, so the next tap acts at
 * once or asks again: the recording ended by itself while the question was open (the sleep timer,
 * low space, storage taken out, the notification's Stop recording), the station stopped or another
 * plays, Recording was switched off, or the question was restored in a new process, where nothing
 * is loaded. It reads only that answer from the player's state, so nothing else the player does
 * runs it again. "Start recording?" names [recordingLimit] when one is set, as the recording stops
 * there by itself.
 */
@Composable
private fun RecordingQuestion(
    player: RadioPlayer,
    recordingOn: Boolean,
    recordingLimit: RecordingLimit,
    pending: MutableState<PendingAction?>,
) {
    val action = pending.value ?: return
    // The answer first from the player's state as it is, so that a question restored where its
    // reason has gone is dropped before it shows; then as it changes, and only then.
    val answers =
        remember(player, action, recordingOn) {
            player.state.map { action.asks(it, recordingOn) }.distinctUntilChanged()
        }
    val first =
        remember(player, action, recordingOn) { action.asks(player.state.value, recordingOn) }
    val asks by answers.collectAsStateWithLifecycle(first)
    if (!asks) {
        SideEffect { pending.value = null }
        return
    }
    val onConfirm = {
        pending.value = null
        // Checked again, as the player may have changed since this question was last composed.
        if (action.asks(player.state.value, recordingOn)) action.runOn(player)
    }
    val onDismiss = { pending.value = null }
    if (action is PendingAction.StartRecording) {
        // The question stands only while this station is loaded, so its name is the one shown.
        val name = remember(player, action) { player.state.value.item?.station?.name.orEmpty() }
        val text =
            if (recordingLimit.length == null) {
                stringResource(R.string.player_start_recording_text, isolated(name))
            } else {
                stringResource(
                    R.string.player_start_recording_text_limit,
                    isolated(name),
                    stringResource(recordingLimit.label),
                )
            }
        ConfirmDialog(
            title = stringResource(R.string.player_start_recording_title),
            text = text,
            confirmLabel = stringResource(action.confirmLabel),
            onConfirm = onConfirm,
            onDismiss = onDismiss,
        )
    } else {
        EndRecordingDialog(
            confirmLabel = stringResource(action.confirmLabel),
            onConfirm = onConfirm,
            onDismiss = onDismiss,
        )
    }
}

/** An action waiting for the answer to the question before a recording starts or ends. */
internal sealed interface PendingAction {
    /** The label of the question's button that confirms it. */
    @get:StringRes val confirmLabel: Int

    /** How it is saved with the screen's state; see [PendingSaver]. */
    val saved: String

    /**
     * Whether it asks first, the player being in [state] and Recording [recordingOn] in Settings:
     * for playing and Exit, whether it would end the recording in progress; for Record and Stop,
     * whether there is still a recording to start or stop on the station asked about.
     */
    fun asks(state: PlayerState, recordingOn: Boolean): Boolean

    fun runOn(player: RadioPlayer)

    data class PlayStation(val stationId: String) : PendingAction {
        override val confirmLabel = R.string.play
        override val saved = "station:$stationId"

        override fun asks(state: PlayerState, recordingOn: Boolean) =
            state.wouldEndRecording(stationId)

        override fun runOn(player: RadioPlayer) = player.playStation(stationId)
    }

    data class PlayRecording(val recordingId: Long) : PendingAction {
        override val confirmLabel = R.string.play
        override val saved = "recording:$recordingId"

        override fun asks(state: PlayerState, recordingOn: Boolean) = state.wouldEndRecording(null)

        override fun runOn(player: RadioPlayer) = player.playRecording(recordingId)
    }

    data object Exit : PendingAction {
        override val confirmLabel = R.string.menu_exit
        override val saved = "exit"

        override fun asks(state: PlayerState, recordingOn: Boolean) = state.wouldEndRecording(null)

        override fun runOn(player: RadioPlayer) = player.exit()
    }

    /**
     * Record on the station with [stationId]: asked while that station is loaded, Record can start
     * and Recording is on. The recording starts as the user confirms, from what is heard then.
     */
    data class StartRecording(val stationId: String) : PendingAction {
        override val confirmLabel = R.string.player_record
        override val saved = "record:$stationId"

        override fun asks(state: PlayerState, recordingOn: Boolean) =
            recordingOn &&
                state.recording == RecordingState.Available &&
                state.liveStationId == stationId

        override fun runOn(player: RadioPlayer) = player.startRecording()
    }

    /** Stop, on the recording of the station with [stationId]: asked while it records. */
    data class StopRecording(val stationId: String) : PendingAction {
        override val confirmLabel = R.string.stop
        override val saved = "stop:$stationId"

        override fun asks(state: PlayerState, recordingOn: Boolean) =
            state.recording == RecordingState.InProgress && state.liveStationId == stationId

        override fun runOn(player: RadioPlayer) = player.stopRecording()
    }
}

/** The ID of the live station loaded; null for a saved recording or nothing. */
private val PlayerState.liveStationId: String?
    get() = (item as? PlayerItem.LiveStation)?.station?.id

/** Saves the waiting action as a short text, which a saved state can hold. */
private val PendingSaver =
    Saver<PendingAction?, String>(
        save = { it?.saved },
        restore = { saved ->
            val (kind, value) = saved.split(':', limit = 2).let { it[0] to it.getOrNull(1) }
            when {
                kind == "exit" -> PendingAction.Exit
                value == null -> null
                kind == "station" -> PendingAction.PlayStation(value)
                kind == "recording" -> value.toLongOrNull()?.let(PendingAction::PlayRecording)
                kind == "record" -> PendingAction.StartRecording(value)
                kind == "stop" -> PendingAction.StopRecording(value)
                else -> null
            }
        },
    )

/**
 * The ID of the station the playing marker is on: the loaded station while the user expects sound
 * from it, that is, while its status is anything but paused and error ([offersPause]); null
 * otherwise, and while a saved recording or nothing is loaded. Favourites marks this station in its
 * rows and tiles, and the Stations page in its rows. It reads only what it needs from the player's
 * state, and changes only when the answer does.
 */
fun RadioPlayer.playingStationId(): Flow<String?> =
    state
        .map { state ->
            (state.item as? PlayerItem.LiveStation)?.station?.id?.takeIf {
                state.status.offersPause
            }
        }
        .distinctUntilChanged()

/** The recording in progress as the player counts it: the audio recorded so far and its size. */
data class RecordedSoFar(val time: Duration, val bytes: Long)

/**
 * The recording in progress as the player counts it, once a second while recording: the player's
 * ticking progress, so only the one part that shows it reads it (the player's recording line, the
 * mini player's timer, Recordings' card and total).
 */
fun RadioPlayer.recordedSoFar(): Flow<RecordedSoFar> =
    progress.map { RecordedSoFar(it.recorded, it.recordedBytes) }.distinctUntilChanged()
