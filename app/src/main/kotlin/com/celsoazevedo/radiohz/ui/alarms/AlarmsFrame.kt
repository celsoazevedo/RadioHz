package com.celsoazevedo.radiohz.ui.alarms

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What Android is asked for, each after a window that says why (docs/features/alarms.md). */
enum class AlarmPermission(val title: Int, val text: Int) {
    /** Alarms & reminders, without which no alarm rings. */
    Alarms(R.string.alarms_allow_title, R.string.alarms_allow_text),

    /** Notifications, for Snooze, Stop and a missed alarm. */
    Notifications(R.string.alarms_notifications_title, R.string.alarms_notifications_text),

    /** Full-screen notifications, for the alarm over the lock screen. */
    FullScreen(R.string.alarms_full_screen_title, R.string.alarms_full_screen_text),
}

/** A message about alarms, shown on whichever page is open. */
sealed interface AlarmNotice {
    /** [alarm] was saved or turned on, and rings when it says. */
    data class Set(val alarm: Alarm) : AlarmNotice

    /** [alarm] was deleted; Undo puts it back. */
    data class Deleted(val alarm: StationAlarm) : AlarmNotice

    /** An alarm is on and Android does not allow it to ring; Allow asks for the permission. */
    data object CannotRing : AlarmNotice

    /** Any other message, by its string resource. */
    data class Text(val text: Int) : AlarmNotice
}

/** What the frame shows of alarms: the permission to ask for now, then the [notice]. */
data class AlarmsFrameState(
    /** The permissions still to ask for, one at a time. */
    val asking: List<AlarmPermission> = emptyList(),
    val notice: AlarmNotice? = null,
)

/**
 * The frame's part of alarms (docs/features/alarms.md): what follows an alarm that is saved, turned
 * on, tried or deleted, whose page may have gone by then, and the check, each time the app opens,
 * that alarms which are on can ring. The frame keeps one for the activity, so that it outlasts a
 * page and a rotation.
 */
class AlarmsFrameViewModel(
    private val alarms: AlarmRepository,
    private val controls: AlarmControls,
) : ViewModel() {
    private val local = MutableStateFlow(AlarmsFrameState())
    val state: StateFlow<AlarmsFrameState> = local.asStateFlow()

    /**
     * Whether the app has been checked since it opened, so that a rotation does not check again.
     */
    private var checked = false

    /**
     * [alarm] was saved or turned on. Asks for the permission alarms cannot do without while it is
     * missing, and, after the user's [first] alarm, for the two they can; then says when it rings.
     */
    fun set(alarm: Alarm, first: Boolean = false) {
        viewModelScope.launch {
            val obstacles = obstacles()
            val asking = buildList {
                if (AlarmObstacle.NotAllowed in obstacles) add(AlarmPermission.Alarms)
                if (first && AlarmObstacle.NoNotifications in obstacles) {
                    add(AlarmPermission.Notifications)
                }
                if (first && AlarmObstacle.NoFullScreen in obstacles) {
                    add(AlarmPermission.FullScreen)
                }
            }
            local.value = AlarmsFrameState(asking, AlarmNotice.Set(alarm))
        }
    }

    /** Try it: rings [alarm] in a minute, once Android allows it. */
    fun tryIt(alarm: Alarm) {
        viewModelScope.launch {
            if (AlarmObstacle.NotAllowed in obstacles()) {
                local.value = AlarmsFrameState(listOf(AlarmPermission.Alarms))
            } else {
                controls.tryIt(alarm)
                local.value = AlarmsFrameState(notice = AlarmNotice.Text(R.string.alarms_trying))
            }
        }
    }

    /** [alarm] was deleted: offers Undo. */
    fun deleted(alarm: StationAlarm) {
        local.value = AlarmsFrameState(notice = AlarmNotice.Deleted(alarm))
    }

    /** Undo: puts [alarm] back. */
    fun undoDelete(alarm: StationAlarm) =
        launchWrite({ local.update { state -> state.copy(notice = AlarmNotice.Text(it)) } }) {
            alarms.restore(alarm)
        }

    /**
     * The app has opened: warns when an alarm is on and cannot ring. Coming back from Android's
     * settings without the permission, that takes the place of when the alarm rings.
     */
    fun opened() {
        if (checked) return
        checked = true
        viewModelScope.launch {
            val on = readOrNull { alarms.alarms.first().any { it.alarm.on } } ?: return@launch
            if (on && AlarmObstacle.NotAllowed in obstacles()) {
                local.update {
                    if (it.notice == null || it.notice is AlarmNotice.Set) {
                        it.copy(notice = AlarmNotice.CannotRing)
                    } else {
                        it
                    }
                }
            }
        }
    }

    /**
     * The app has left the screen, other than for a rotation: the next time it opens is checked.
     */
    fun closed() {
        checked = false
    }

    /** Asks for [permission], after the message that offers it. */
    fun ask(permission: AlarmPermission) = local.update { it.copy(asking = listOf(permission)) }

    /**
     * The window for the first permission was answered. One not given leaves nothing to say of when
     * the alarm rings: that it cannot takes its place.
     */
    fun asked(continued: Boolean) = local.update { state ->
        val refused = !continued && state.asking.firstOrNull() == AlarmPermission.Alarms
        AlarmsFrameState(
            state.asking.drop(1),
            if (refused && state.notice is AlarmNotice.Set) AlarmNotice.CannotRing
            else state.notice,
        )
    }

    /** [notice] has shown. */
    fun shown(notice: AlarmNotice) = local.update {
        if (it.notice == notice) it.copy(notice = null) else it
    }

    private suspend fun obstacles(): Set<AlarmObstacle> = readOrNull {
        controls.obstacles()
    }
        .orEmpty()
}

/** The frame's [AlarmsFrameViewModel], for the pages of alarms; null without the frame. */
val LocalAlarmsFrame = staticCompositionLocalOf<AlarmsFrameViewModel?> { null }

/**
 * What the frame shows of [model]'s: the window before each permission, with Cancel and Continue,
 * then its message in [snackbars], while the app is on screen. That alarms cannot ring is not said
 * over the page of alarms, which says so itself: [onAlarms].
 */
@Composable
fun AlarmsFrame(model: AlarmsFrameViewModel, snackbars: SnackbarHostState, onAlarms: Boolean) {
    val state by model.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    LifecycleStartEffect(model) {
        model.opened()
        onStopOrDispose { if (activity?.isChangingConfigurations != true) model.closed() }
    }
    val fix = rememberObstacleFix()
    // The answer is read anew where it matters: by the page of alarms, and at the next alarm.
    val notifications = rememberLauncherForActivityResult(RequestPermission()) {}
    val asking = state.asking.firstOrNull()
    if (asking != null) {
        ConfirmDialog(
            title = stringResource(asking.title),
            text = stringResource(asking.text),
            confirmLabel = stringResource(R.string.alarms_continue),
            onConfirm = {
                model.asked(continued = true)
                when (asking) {
                    AlarmPermission.Alarms -> fix(AlarmObstacle.NotAllowed)
                    AlarmPermission.Notifications ->
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    AlarmPermission.FullScreen -> fix(AlarmObstacle.NoFullScreen)
                }
            },
            onDismiss = { model.asked(continued = false) },
        )
        return
    }
    val notice = state.notice ?: return
    NoticeMessage(notice, model, snackbars, onAlarms)
}

/** Shows [notice] in [snackbars], with its action, and marks it shown once it has gone. */
@Composable
private fun NoticeMessage(
    notice: AlarmNotice,
    model: AlarmsFrameViewModel,
    snackbars: SnackbarHostState,
    onAlarms: Boolean,
) {
    val resources = LocalResources.current
    val formats by rememberUpdatedState(rememberTimeFormats())
    val clock = LocalClock.current
    val pageSaysSo by rememberUpdatedState(onAlarms)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(notice, model, snackbars, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val message =
                when (notice) {
                    is AlarmNotice.Set -> {
                        val now = ZonedDateTime.now(clock)
                        notice.alarm.nextRing(now)?.let {
                            ringText(
                                resources,
                                formats,
                                now,
                                it,
                                R.string.alarms_saved_in,
                                R.string.alarms_saved_at,
                            )
                        }
                    }
                    is AlarmNotice.Deleted -> resources.getString(R.string.alarms_deleted)
                    AlarmNotice.CannotRing ->
                        resources.getString(R.string.alarms_cannot_ring).takeIf { !pageSaysSo }
                    is AlarmNotice.Text -> resources.getString(notice.text)
                }
            val action =
                when (notice) {
                    is AlarmNotice.Deleted -> resources.getString(R.string.undo)
                    AlarmNotice.CannotRing -> resources.getString(R.string.alarms_allow)
                    else -> null
                }
            val result = message?.let {
                snackbars.showSnackbar(it, action, duration = SnackbarDuration.Long)
            }
            if (result == SnackbarResult.ActionPerformed) {
                when (notice) {
                    is AlarmNotice.Deleted -> model.undoDelete(notice.alarm)
                    AlarmNotice.CannotRing -> model.ask(AlarmPermission.Alarms)
                    else -> {}
                }
            }
            model.shown(notice)
        }
    }
}
