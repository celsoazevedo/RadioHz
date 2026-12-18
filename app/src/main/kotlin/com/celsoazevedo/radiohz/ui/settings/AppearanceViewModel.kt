package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What Settings › Appearance shows (docs/features/settings-and-menu.md, appearance). */
data class AppearanceState(
    /**
     * The chosen theme, wallpaper colours, mode and pure black; null until the settings are read.
     */
    val appearance: Appearance? = null,
    /** A one-off message, such as a failed write, for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/**
 * The settings Appearance changes, and the theme reads: the frame reads only these, so that other
 * settings do not recompose the app.
 */
data class Appearance(
    val theme: Theme,
    val mode: Mode,
    val pureBlack: Boolean,
    val wallpaperColours: Boolean,
)

/** The settings' [Appearance]. */
val Settings.appearance: Appearance
    get() = Appearance(theme, mode, pureBlack, wallpaperColours)

/**
 * The logic of Settings › Appearance: each choice is written to the settings at once, and the app's
 * theme, which reads them, follows.
 */
class AppearanceViewModel(private val settings: SettingsRepository) : ViewModel() {
    private val message = MutableStateFlow<Int?>(null)

    val state: StateFlow<AppearanceState> =
        combine(
                settings.settings.map { it.appearance }.distinctUntilChanged(),
                message,
            ) { appearance, message ->
                AppearanceState(appearance, message)
            }
            .stateForPage(viewModelScope, AppearanceState())

    fun setTheme(theme: Theme) = write { it.copy(theme = theme) }

    fun setWallpaperColours(on: Boolean) = write { it.copy(wallpaperColours = on) }

    fun setMode(mode: Mode) = write { it.copy(mode = mode) }

    fun setPureBlack(on: Boolean) = write { it.copy(pureBlack = on) }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /** Writes a change; a failure says so in [AppearanceState.message]. */
    private fun write(transform: (Settings) -> Settings) =
        launchWrite({ message.value = it }) { settings.update(transform) }
}
