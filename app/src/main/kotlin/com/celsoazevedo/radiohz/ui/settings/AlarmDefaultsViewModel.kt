package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What Settings › Alarm defaults shows (docs/features/settings-and-menu.md, alarm defaults). */
data class AlarmDefaultsState(
    /** What a new alarm starts with; null until the settings are read. */
    val choices: AlarmChoices? = null,
    /** A one-off message, such as a failed write, for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/**
 * The logic of Settings › Alarm defaults: each choice is written to the settings at once, and the
 * next alarm added starts with it.
 */
class AlarmDefaultsViewModel(private val settings: SettingsRepository) : ViewModel() {
    private val message = MutableStateFlow<Int?>(null)

    val state: StateFlow<AlarmDefaultsState> =
        combine(
                settings.settings.map { it.newAlarms }.distinctUntilChanged(),
                message,
                ::AlarmDefaultsState,
            )
            .stateForPage(viewModelScope, AlarmDefaultsState())

    /** Writes the choices [change] makes of those stored; a failure says so. */
    fun change(change: (AlarmChoices) -> AlarmChoices) =
        launchWrite({ message.value = it }) {
            settings.update { it.copy(newAlarms = change(it.newAlarms)) }
        }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }
}
