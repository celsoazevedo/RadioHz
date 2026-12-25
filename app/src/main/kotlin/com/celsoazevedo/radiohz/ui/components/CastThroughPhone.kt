package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.cast.CastState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Play through this device (docs/settings.md), the one setting that two places show: Settings ›
 * Cast and the Cast sheet over Now playing. Each has it in its own view [model], and changes it
 * through here; the player, which reads the setting, follows at once.
 */
class CastThroughPhone(
    private val model: ViewModel,
    private val settings: SettingsRepository,
    player: RadioPlayer,
) {
    /** Whether it is on; null until the settings are read. */
    val on: StateFlow<Boolean?> =
        settings.settings
            .map { it.castThroughPhone }
            .distinctUntilChanged()
            .stateForPage(model.viewModelScope, null)

    /**
     * Whether switching it off now ends the recording in progress: one made while casting, which
     * records what this device receives.
     */
    val offEndsRecording: StateFlow<Boolean> =
        combine(player.state, player.cast?.state ?: flowOf(CastState())) { state, casting ->
                state.recording == RecordingState.InProgress && casting.device != null
            }
            .distinctUntilChanged()
            .stateForPage(model.viewModelScope, false)

    private val mutableMessage = MutableStateFlow<Int?>(null)

    /** That a change could not be written, for the snackbar; null once it has shown. */
    val message: StateFlow<Int?> = mutableMessage.asStateFlow()

    fun set(on: Boolean) =
        model.launchWrite({ mutableMessage.value = it }) {
            settings.update { it.copy(castThroughPhone = on) }
        }

    /** The message has shown. */
    fun messageShown() {
        mutableMessage.value = null
    }
}

/** Shows [setting]'s message in the app's snackbar, on the screen it was changed on. */
@Composable
fun CastThroughPhoneMessage(setting: CastThroughPhone) {
    val message by setting.message.collectAsStateWithLifecycle()
    SnackbarMessage(message?.let { stringResource(it) }, setting::messageShown)
}

/**
 * The switch of [setting], which is [on], with [detail] under it: what it does and is for.
 * Switching it off asks first if a recording would end.
 */
@Composable
fun CastThroughPhoneRow(setting: CastThroughPhone, on: Boolean, @StringRes detail: Int) {
    val ends by setting.offEndsRecording.collectAsStateWithLifecycle()
    val turnOff =
        endingRecording(on && ends, stringResource(R.string.player_sleep_timer_turn_off)) {
            setting.set(false)
        }
    SwitchRow(
        label = stringResource(R.string.cast_through_phone),
        checked = on,
        onCheckedChange = { if (it) setting.set(true) else turnOff() },
        description = stringResource(detail),
    )
}
