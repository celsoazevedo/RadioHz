package com.celsoazevedo.radiohz.ui.player

import android.content.Intent
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.StreamFormat
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.playback.cast.CastKind
import com.celsoazevedo.radiohz.playback.cast.CastLog
import com.celsoazevedo.radiohz.playback.cast.CastSound
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.ui.components.CastThroughPhone
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.SheetHeader
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.castThroughPhone
import com.celsoazevedo.radiohz.ui.components.startOtherApp
import com.celsoazevedo.radiohz.ui.format.bitrateLabel
import com.celsoazevedo.radiohz.ui.format.formatAndBitrate
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.label
import com.celsoazevedo.radiohz.ui.format.separator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import java.net.InetAddress

/**
 * The options page of the Cast sheet: Play through this device, [setting], which is [throughPhone],
 * and what it sends, [sound]; and what there is to know, of the connection to the device in
 * [casting], if any, what it is [sent] of the [station], whose stream is in [streamFormat], and of
 * what casting leaves out. Its back button calls [onBack].
 */
@Composable
internal fun CastOptions(
    casting: CastState,
    setting: CastThroughPhone,
    throughPhone: Boolean,
    sound: CastSound,
    sent: CastSent?,
    station: Station?,
    streamFormat: StreamFormat?,
    onBack: () -> Unit,
) {
    val device = casting.device
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.pageMargin)) {
        SheetHeader(
            title = stringResource(R.string.cast_options),
            icon = R.drawable.ic_arrow_back,
            iconLabel = stringResource(R.string.back),
            onIconClick = onBack,
            supporting = device?.name,
        )
        Group {
            castThroughPhone(setting, throughPhone, sound)
        }
        Group(
            heading =
                stringResource(
                    if (device == null) R.string.cast_while else R.string.cast_about_connection,
                ),
        ) {
            if (device != null) {
                item { CastConnection(device.kind) }
                item { CastDeviceRow(device, casting.verified, casting.address) }
                item(visible = casting.verified == false) {
                    ListRow(
                        headline = stringResource(R.string.cast_not_verified),
                        leading = { TonalIcon(R.drawable.ic_info_i) },
                    )
                }
                item(visible = sent != null) {
                    val shown = rememberLastNonNull(sent) ?: return@item
                    CastSoundRow(shown, station, streamFormat)
                }
            }
            // Through this device, they show as when it plays itself.
            item(visible = !throughPhone) {
                Fact(
                    R.drawable.ic_queue_music,
                    R.string.cast_limits,
                    R.string.cast_limits_detail,
                )
            }
            item {
                Fact(
                    R.drawable.ic_voicemail,
                    R.string.cast_recordings,
                    R.string.cast_recordings_detail,
                )
            }
        }
        ShareLog()
    }
}

/** Whether the connection to a device of [kind] is encrypted: never to a DLNA one. */
@Composable
internal fun CastConnection(kind: CastKind) {
    val dlna = kind == CastKind.Dlna
    Fact(
        if (dlna) R.drawable.ic_info_i else R.drawable.ic_shield,
        R.string.cast_connection,
        if (dlna) R.string.cast_dlna_open else R.string.cast_encrypted,
    )
}

/**
 * The [device]: its kind, genuine where it proved to be one, [verified], and its [address] on the
 * network, once known.
 */
@Composable
internal fun CastDeviceRow(device: CastDevice, verified: Boolean?, address: InetAddress?) {
    val locale = LocalConfiguration.current.locales[0]
    val kind =
        stringResource(
            when {
                device.kind == CastKind.Dlna -> R.string.cast_kind_dlna
                verified == true -> R.string.cast_verified
                else -> R.string.cast_kind_google
            },
        )
    val where = address?.hostAddress?.let { isolated(it, locale) }
    ListRow(
        headline = stringResource(R.string.cast_device),
        supporting = if (where == null) kind else kind + separator(locale) + where,
        leading = { TonalIcon(device.icon) },
    )
}

/** What the device is [sent] of the [station], whose stream is in [streamFormat]. */
@Composable
internal fun CastSoundRow(sent: CastSent, station: Station?, streamFormat: StreamFormat?) {
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val text =
        when (sent) {
            CastSent.FromStation ->
                station
                    ?.let { formatAndBitrate(resources, it, null) }
                    ?.let {
                        stringResource(R.string.cast_sound_from_station, it)
                    } ?: stringResource(R.string.cast_sound_from_station_plain)
            is CastSent.AsItIs ->
                stringResource(
                    R.string.cast_sound_as_it_is,
                    station?.let { formatAndBitrate(resources, it, streamFormat) }
                        ?: stringResource(sent.format.label),
                )
            is CastSent.Converted -> {
                val format = stringResource(sent.format.label)
                val kbps = bitrateLabel(resources, sent.kbps)
                stringResource(
                    R.string.cast_sound_converted,
                    if (kbps == null) format
                    else
                        stringResource(R.string.format_and_bitrate, isolated(format, locale), kbps),
                )
            }
            CastSent.Uncompressed -> stringResource(R.string.cast_sound_uncompressed)
        }
    ListRow(
        headline = stringResource(R.string.cast_sound),
        supporting = text,
        leading = { TonalIcon(R.drawable.ic_audio_file) },
    )
}

/** Something to know: [title], and under it [detail]. */
@Composable
private fun Fact(@DrawableRes icon: Int, @StringRes title: Int, @StringRes detail: Int) {
    ListRow(
        headline = stringResource(title),
        supporting = stringResource(detail),
        leading = { TonalIcon(icon) },
    )
}

/** Prototype only: hands the log to an app the tester picks. */
@Composable
private fun ShareLog() {
    val context = LocalContext.current
    TextButton(
        onClick = {
            val phone = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(
                        Intent.EXTRA_TEXT,
                        "${context.packageName}\n$phone\n${CastLog.text()}",
                    )
            startOtherApp(context, Intent.createChooser(send, null))
        },
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.TextButtonContentPadding,
        modifier = Modifier.padding(horizontal = 4.dp).padding(top = 8.dp),
    ) {
        Text(stringResource(R.string.cast_share_log))
    }
}
