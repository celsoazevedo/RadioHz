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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.PhoneClock
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
    /**
     * [alarm] was added, given a new time or turned on, and rings at [rings]. Shown again after the
     * app was left, it still speaks of that ring, and says nothing once the time has passed.
     */
    data class Set(val alarm: Alarm, val rings: ZonedDateTime?) : AlarmNotice

    /** [alarms] were deleted together; Undo puts them back. */
    data class Deleted(val alarms: List<StationAlarm>) : AlarmNotice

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
 * The frame's part of alarms (docs/features/alarms.md): what follows an alarm that is set, turned
 * on, tried or deleted, whose page may have gone by then, and the check, each time the app opens,
 * after an import or Undo brings alarms, and as alarms are switched on in Settings, that those
 * which are on can ring. It also makes Alarms a tab once there is an alarm, unless the user has
 * chosen whether it is. The frame keeps one for the activity, so that it outlasts a page and a
 * rotation.
 */
class AlarmsFrameViewModel(
    private val alarms: AlarmRepository,
    private val controls: AlarmControls,
    private val settings: SettingsRepository,
    backup: BackupRepository,
) : ViewModel() {
    private val local = MutableStateFlow(AlarmsFrameState())
    val state: StateFlow<AlarmsFrameState> = local.asStateFlow()

    /**
     * Whether the app has been checked since it opened, so that a rotation does not check again.
     */
    private var checked = false

    private val mutableSetAnew = MutableStateFlow<Long?>(null)

    /**
     * The ID of the alarm that rings, once the user has given it a new time or turned it on since:
     * a new alarm from then on, which rings at its next time whatever becomes of the ringing. Null
     * otherwise.
     */
    val setAnew: StateFlow<Long?> = mutableSetAnew.asStateFlow()

    init {
        viewModelScope.launch {
            controls.ringing
                .map { it.realId }
                .distinctUntilChanged()
                .collect { mutableSetAnew.value = null }
        }
        // From whatever brings the first alarm, the user or a backup. A tab that cannot be decided
        // now, as when the device's storage fails, is once the app opens again.
        viewModelScope.launch {
            combine(settings.settings, alarms.alarms) { settings, alarms ->
                    settings.alarmsTab == null && alarms.isNotEmpty()
                }
                .distinctUntilChanged()
                .catch { emit(false) }
                .collect { due ->
                    if (due) {
                        readOrNull {
                            settings.update { it.copy(alarmsTab = it.alarmsTab ?: true) }
                        }
                    }
                }
        }
        // When an alarm rings is no longer so once it is off or for other days.
        viewModelScope.launch {
            alarms.alarms
                .catch {}
                .collect { all ->
                    local.update { state ->
                        val said = (state.notice as? AlarmNotice.Set)?.alarm
                        val now = all.find { it.alarm.id == said?.id }?.alarm
                        if (said == null || now == null || now.on && now.days == said.days) state
                        else state.copy(notice = null)
                    }
                }
        }
        // Off in Settings, no alarm rings, whatever was said of one; on again, whether they can.
        viewModelScope.launch {
            var wereOn = true
            settings.settings
                .map { it.alarms }
                .distinctUntilChanged()
                .catch {}
                .collect { on ->
                    if (on && !wereOn) check()
                    if (!on) {
                        local.update {
                            if (it.notice is AlarmNotice.Deleted) it else it.copy(notice = null)
                        }
                    }
                    wereOn = on
                }
        }
        // A backup's alarms come while the app is open, past the check as it opened.
        viewModelScope.launch {
            var before = 0
            backup.outcomes
                .map { all -> all.count { it == TransferOutcome.Import(ImportResult.Imported) } }
                .collect { imported ->
                    if (imported > before) check()
                    before = imported
                }
        }
    }

    /**
     * [set] were added, given a new time or turned on, together. Asks for the permission alarms
     * cannot do without while it is missing, and, after the user's [first] alarm, for the two they
     * can; then says when the next of them rings.
     */
    fun set(set: List<Alarm>, first: Boolean = false) {
        val ringing = controls.ringing.value.realId
        if (set.any { it.id == ringing }) mutableSetAnew.value = ringing
        val now = ZonedDateTime.now(PhoneClock)
        val (alarm, rings) =
            set.map { it to it.nextRing(now) }
                .minWithOrNull(compareBy(nullsLast()) { (_, rings) -> rings }) ?: return
        val obstacles = controls.obstacles()
        val asking = buildList {
            if (AlarmObstacle.NotAllowed in obstacles) add(AlarmPermission.Alarms)
            if (first && AlarmObstacle.NoNotifications in obstacles) {
                add(AlarmPermission.Notifications)
            }
            if (first && AlarmObstacle.NoFullScreen in obstacles) add(AlarmPermission.FullScreen)
        }
        local.value = AlarmsFrameState(asking, AlarmNotice.Set(alarm, rings))
    }

    /**
     * Says that alarms cannot ring, when one is on, alarms are on in Settings, and Android does not
     * allow it.
     */
    private suspend fun check() {
        val on =
            readOrNull {
                settings.settings.first().alarms && alarms.alarms.first().any { it.alarm.on }
            } ?: return
        if (on && AlarmObstacle.NotAllowed in controls.obstacles()) {
            local.update {
                if (it.notice == null || it.notice is AlarmNotice.Set) {
                    it.copy(notice = AlarmNotice.CannotRing)
                } else {
                    it
                }
            }
        }
    }

    /** Try it: rings [alarm] in a minute, once Android allows it. */
    fun tryIt(alarm: Alarm) {
        if (AlarmObstacle.NotAllowed in controls.obstacles()) {
            local.value = AlarmsFrameState(listOf(AlarmPermission.Alarms))
        } else {
            controls.tryIt(alarm)
            local.value = AlarmsFrameState(notice = AlarmNotice.Text(R.string.alarms_trying))
        }
    }

    /** [deleted] were deleted together: offers Undo. */
    fun deleted(deleted: List<StationAlarm>) {
        local.value = AlarmsFrameState(notice = AlarmNotice.Deleted(deleted))
    }

    /** Undo: puts [deleted] back. */
    fun undoDelete(deleted: List<StationAlarm>) {
        shown(AlarmNotice.Deleted(deleted))
        launchWrite({ local.update { state -> state.copy(notice = AlarmNotice.Text(it)) } }) {
            deleted.forEach { alarms.restore(it) }
            check()
        }
    }

    /**
     * Notifications were asked for, and Android showed no question, as before Android 13, once the
     * user has refused for good, or with the alarms' own kind of them off: calls [open], which
     * opens their settings, while they are still off.
     */
    fun notificationsNotAsked(open: () -> Unit) {
        if (AlarmObstacle.NoNotifications in controls.obstacles()) open()
    }

    /**
     * The app has opened: warns when an alarm is on and cannot ring. Coming back from Android's
     * settings without the permission, that takes the place of when the alarm rings.
     */
    fun opened() {
        if (checked) return
        checked = true
        viewModelScope.launch { check() }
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
}

/** Longer than the longest wait between the two taps of a double tap, 300 ms. */
private val SECOND_TAP = 400.milliseconds

/** The ID of the user's alarm that rings, or null while none does, or one of Try it. */
internal val RingingAlarm?.realId: Long?
    get() = this?.takeUnless { it.trial }?.alarm?.id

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
    // Whether Android would say why: only then, before or after, has it a question to show. A first
    // question left with Back is taken for none, and opens the settings.
    fun saysWhy() =
        activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) ==
            true
    var saidWhy by rememberSaveable { mutableStateOf(false) }
    val notifications =
        rememberLauncherForActivityResult(RequestPermission()) {
            if (!saidWhy && !saysWhy()) {
                model.notificationsNotAsked { fix(AlarmObstacle.NoNotifications) }
            }
        }
    val asking = state.asking.firstOrNull()
    if (asking != null) {
        // Each window comes once a second tap has gone by, on what it follows or on the window
        // before it, which would answer it unread; and with the app in front, not behind Android's
        // settings.
        var due by remember(asking) { mutableStateOf(false) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(asking, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(SECOND_TAP)
                due = true
            }
        }
        if (!due) return
        ConfirmDialog(
            title = stringResource(asking.title),
            text = stringResource(asking.text),
            confirmLabel = stringResource(R.string.alarms_continue),
            onConfirm = {
                model.asked(continued = true)
                when (asking) {
                    AlarmPermission.Alarms -> fix(AlarmObstacle.NotAllowed)
                    AlarmPermission.Notifications -> {
                        saidWhy = saysWhy()
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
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
                        notice.rings
                            ?.takeIf { it.isAfter(now) }
                            ?.let {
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
                    is AlarmNotice.Deleted -> {
                        val count = notice.alarms.size
                        if (count == 1) resources.getString(R.string.alarms_deleted)
                        else formatCount(resources, R.plurals.alarms_deleted_selected, count)
                    }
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
                    is AlarmNotice.Deleted -> model.undoDelete(notice.alarms)
                    AlarmNotice.CannotRing -> model.ask(AlarmPermission.Alarms)
                    else -> {}
                }
            }
            model.shown(notice)
        }
    }
}
