package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.cast.CastSound
import com.celsoazevedo.radiohz.playback.cast.castSoundOf
import com.celsoazevedo.radiohz.ui.format.bitrateLabel
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Play through this device and what it sends (docs/settings.md), the settings that two places show:
 * Settings' Cast options and the Cast sheet over Now playing. Each has them in its own view
 * [model], and changes them through here; the player, which reads them, follows at once.
 */
class CastThroughPhone(private val model: ViewModel, private val settings: SettingsRepository) {
    /** Whether it is on; null until the settings are read. */
    val on: StateFlow<Boolean?> =
        settings.settings
            .map { it.castThroughPhone }
            .distinctUntilChanged()
            .stateForPage(model.viewModelScope, null)

    /** What is sent while it is on; null until the settings are read. */
    val sound: StateFlow<CastSound?> =
        settings.settings
            .map(::castSoundOf)
            .distinctUntilChanged()
            .stateForPage(model.viewModelScope, null)

    private val mutableMessage = MutableStateFlow<Int?>(null)

    /** That a change could not be written, for the snackbar; null once it has shown. */
    val message: StateFlow<Int?> = mutableMessage.asStateFlow()

    fun set(on: Boolean) = write { it.copy(castThroughPhone = on) }

    fun setFormat(format: CastFormat) = write { it.copy(castFormat = format) }

    /** Sets the bitrate of [format], AAC or Opus, which each keeps. */
    fun setBitrate(format: ConvertedFormat, kbps: Int) = write {
        when (format) {
            ConvertedFormat.Aac -> it.copy(castAacBitrate = kbps)
            ConvertedFormat.Opus -> it.copy(castOpusBitrate = kbps)
            ConvertedFormat.Flac -> it
        }
    }

    private fun write(change: (Settings) -> Settings) =
        model.launchWrite({ mutableMessage.value = it }) { settings.update(change) }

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
 * The switch of [setting], which is [on]; and while it is on, what is sent, [sound]: the audio
 * format, and the bitrate for a format that has one. Each row has its icon in Cast options,
 * [icons].
 */
fun GroupScope.castThroughPhone(
    setting: CastThroughPhone,
    on: Boolean,
    sound: CastSound,
    icons: Boolean = false,
) {
    item {
        CastThroughPhoneRow(setting, on, if (icons) R.drawable.ic_cast_through_device else null)
    }
    item(visible = on) {
        ChoiceRow(
            R.string.cast_format,
            icon = if (icons) R.drawable.ic_sync_alt else null,
            choices = CastFormat.entries.map { stringResource(it.label) },
            selected = sound.format.ordinal,
            details = CastFormat.entries.map { stringResource(it.note) },
            note = stringResource(R.string.cast_format_note),
        ) {
            setting.setFormat(CastFormat.entries[it])
        }
    }
    item(visible = on && sound.format.hasBitrate) {
        // The last format with a bitrate, which the row shows as it goes when FLAC is chosen.
        val target =
            rememberLastNonNull(sound.format.converted?.takeIf { it.castBitrates.isNotEmpty() })
                ?: return@item
        val resources = LocalResources.current
        val bitrates = target.castBitrates
        ChoiceRow(
            R.string.settings_bitrate,
            icon = if (icons) R.drawable.ic_speed else null,
            choices = bitrates.map { bitrateLabel(resources, it).orEmpty() },
            selected = bitrates.indexOf(sound.bitrateOf(target)),
        ) {
            setting.setBitrate(target, bitrates[it])
        }
    }
}

/**
 * The setting [name], with [icon] and the one [selected] of [choices] under it; a tap opens a
 * window of them, with their [details] and [note], and a choice there closes it and is handed to
 * [onSelect].
 */
@Composable
private fun ChoiceRow(
    @StringRes name: Int,
    @DrawableRes icon: Int?,
    choices: List<String>,
    selected: Int,
    details: List<String> = emptyList(),
    note: String? = null,
    onSelect: (Int) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    OptionRow(name, choices[selected], icon) { choosing = true }
    if (choosing) {
        ChoiceDialog(
            title = stringResource(name),
            choices = choices,
            selected = selected,
            onSelect = {
                choosing = false
                onSelect(it)
            },
            onDismiss = { choosing = false },
            details = details,
            note = note,
        )
    }
}

@get:StringRes
private val CastFormat.label: Int
    get() =
        when (this) {
            CastFormat.Automatic -> R.string.cast_format_automatic
            CastFormat.Aac -> R.string.format_aac
            CastFormat.Opus -> R.string.format_opus
            CastFormat.Flac -> R.string.format_flac
        }

/** What each format is for, under its name in the window of the formats. */
@get:StringRes
private val CastFormat.note: Int
    get() =
        when (this) {
            CastFormat.Automatic -> R.string.cast_format_automatic_note
            CastFormat.Aac -> R.string.settings_aac_note
            CastFormat.Opus -> R.string.cast_format_opus_note
            CastFormat.Flac -> R.string.cast_format_flac_note
        }

/**
 * The switch of [setting], which is [on], with [icon] and what it does and is for under it. A
 * recording goes on through this device whatever it says.
 */
@Composable
private fun CastThroughPhoneRow(setting: CastThroughPhone, on: Boolean, @DrawableRes icon: Int?) {
    SwitchRow(
        label = stringResource(R.string.cast_through_phone),
        checked = on,
        onCheckedChange = setting::set,
        description = stringResource(R.string.cast_through_phone_detail),
        icon = icon,
    )
}
