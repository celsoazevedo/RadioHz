package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.BufferBeforePlaying
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What Settings › Playback shows (docs/features/settings-and-menu.md, playback). */
data class PlaybackState(
    /** The page's settings; null until they are read. */
    val playback: PlaybackChoice? = null,
    /** A one-off message, such as a failed write, for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/** The settings Playback changes. */
data class PlaybackChoice(
    val buffer: BufferBeforePlaying,
    val keepTrying: KeepTrying,
    val songArtwork: Boolean,
    val songArtworkWifiOnly: Boolean,
)

/**
 * The logic of Settings › Playback: each choice is written to the settings at once, and the player,
 * which reads them, follows.
 */
class PlaybackViewModel(private val settings: SettingsRepository) : ViewModel() {
    private val message = MutableStateFlow<Int?>(null)

    val state: StateFlow<PlaybackState> =
        combine(
                settings.settings
                    .map {
                        PlaybackChoice(
                            it.bufferBeforePlaying,
                            it.keepTrying,
                            it.songArtwork,
                            it.songArtworkWifiOnly,
                        )
                    }
                    .distinctUntilChanged(),
                message,
            ) { playback, message ->
                PlaybackState(playback, message)
            }
            .stateForPage(viewModelScope, PlaybackState())

    fun setBuffer(buffer: BufferBeforePlaying) = write { it.copy(bufferBeforePlaying = buffer) }

    fun setKeepTrying(keepTrying: KeepTrying) = write { it.copy(keepTrying = keepTrying) }

    fun setSongArtwork(on: Boolean) = write { it.copy(songArtwork = on) }

    fun setSongArtworkWifiOnly(on: Boolean) = write { it.copy(songArtworkWifiOnly = on) }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /** Writes a change; a failure says so in [PlaybackState.message]. */
    private fun write(transform: (Settings) -> Settings) =
        launchWrite({ message.value = it }) { settings.update(transform) }
}
