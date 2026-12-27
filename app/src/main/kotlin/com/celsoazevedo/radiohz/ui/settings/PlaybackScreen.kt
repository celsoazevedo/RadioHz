package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Settings › Playback (docs/features/settings-and-menu.md, playback): Buffer before playing and
 * Keep trying for, one group, each showing its choice and opening a window of its choices, each of
 * Buffer before playing's with its upside and downside. Each choice applies at once.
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
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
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
