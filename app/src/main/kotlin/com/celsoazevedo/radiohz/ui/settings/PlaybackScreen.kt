package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.BufferBeforePlaying
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.ui.components.ChoiceDialog
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.OptionRow
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.components.scrollingPage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Settings › Playback (docs/features/settings-and-menu.md, playback), one group: Buffer before
 * playing and Keep trying for, each showing its choice and opening a window of its choices, each of
 * Buffer before playing's with its upside and downside; and Song artwork, a switch, with Only on
 * Wi-Fi, another, under it while it is on. Each choice applies at once.
 */
@Composable
fun PlaybackScreen(model: PlaybackViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    // The window of choices open, kept through a rotation.
    var choosing by rememberSaveable { mutableStateOf<PlaybackSetting?>(null) }
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    SubPage(
        Destination.Playback,
        stringResource(R.string.settings_playback),
        navigator::back,
    ) { padding ->
        // Nothing shows before the settings are read, so that no row moves as they arrive.
        val playback = state.playback ?: return@SubPage
        Column(
            Modifier.scrollingPage(padding),
        ) {
            Group {
                item {
                    OptionRow(
                        R.string.playback_buffer,
                        stringResource(playback.buffer.label),
                        R.drawable.ic_speed,
                    ) {
                        choosing = PlaybackSetting.Buffer
                    }
                }
                item {
                    OptionRow(
                        R.string.playback_keep_trying,
                        stringResource(playback.keepTrying.label),
                        R.drawable.ic_update,
                    ) {
                        choosing = PlaybackSetting.KeepTrying
                    }
                }
                item {
                    SwitchRow(
                        label = stringResource(R.string.playback_song_artwork),
                        checked = playback.songArtwork,
                        onCheckedChange = model::setSongArtwork,
                        description = stringResource(R.string.playback_song_artwork_note),
                        icon = R.drawable.ic_image,
                    )
                }
                item(visible = playback.songArtwork) {
                    SwitchRow(
                        label = stringResource(R.string.sources_icecast_wifi_only),
                        checked = playback.songArtworkWifiOnly,
                        onCheckedChange = model::setSongArtworkWifiOnly,
                        description = stringResource(R.string.playback_song_artwork_wifi_only_note),
                        icon = R.drawable.ic_wifi,
                    )
                }
            }
        }
    }

    val playback = state.playback ?: return
    when (choosing) {
        null -> Unit
        PlaybackSetting.Buffer ->
            ChoiceDialog(
                title = stringResource(R.string.playback_buffer),
                choices = BufferBeforePlaying.entries.map { stringResource(it.label) },
                details = BufferBeforePlaying.entries.map { stringResource(it.detail) },
                note = stringResource(R.string.playback_buffer_note),
                selected = playback.buffer.ordinal,
                onSelect = {
                    choosing = null
                    model.setBuffer(BufferBeforePlaying.entries[it])
                },
                onDismiss = { choosing = null },
            )
        PlaybackSetting.KeepTrying ->
            ChoiceDialog(
                title = stringResource(R.string.playback_keep_trying),
                choices = KeepTrying.entries.map { stringResource(it.label) },
                details =
                    KeepTrying.entries.map {
                        if (it == KeepTrying.UntilStopped) {
                            stringResource(R.string.playback_keep_trying_until_stopped_detail)
                        } else {
                            null
                        }
                    },
                note = stringResource(R.string.playback_keep_trying_note),
                selected = playback.keepTrying.ordinal,
                onSelect = {
                    choosing = null
                    model.setKeepTrying(KeepTrying.entries[it])
                },
                onDismiss = { choosing = null },
            )
    }
}

/** The settings Playback chooses in a window of their own. */
private enum class PlaybackSetting {
    Buffer,
    KeepTrying,
}

/** Each choice of Buffer before playing's name. */
@get:StringRes
internal val BufferBeforePlaying.label: Int
    get() =
        when (this) {
            BufferBeforePlaying.Shorter -> R.string.playback_buffer_shorter
            BufferBeforePlaying.Standard -> R.string.playback_buffer_standard
            BufferBeforePlaying.Longer -> R.string.playback_buffer_longer
        }

/** Each choice of Buffer before playing's upside and downside. */
@get:StringRes
private val BufferBeforePlaying.detail: Int
    get() =
        when (this) {
            BufferBeforePlaying.Shorter -> R.string.playback_buffer_shorter_detail
            BufferBeforePlaying.Standard -> R.string.playback_buffer_standard_detail
            BufferBeforePlaying.Longer -> R.string.playback_buffer_longer_detail
        }

/** Each choice of Keep trying for's name. */
@get:StringRes
internal val KeepTrying.label: Int
    get() =
        when (this) {
            KeepTrying.TwoMinutes -> R.string.playback_keep_trying_2_minutes
            KeepTrying.TenMinutes -> R.string.playback_keep_trying_10_minutes
            KeepTrying.UntilStopped -> R.string.playback_keep_trying_until_stopped
        }
