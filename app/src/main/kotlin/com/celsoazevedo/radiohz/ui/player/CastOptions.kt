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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.cast.CastKind
import com.celsoazevedo.radiohz.playback.cast.CastLog
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.ui.components.CastThroughPhone
import com.celsoazevedo.radiohz.ui.components.CastThroughPhoneRow
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.SheetHeader
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.startOtherApp
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * The options page of the Cast sheet: Play through this device, [setting], which is [throughPhone];
 * and what there is to know, of the connection to the device in [casting], if any, and of what
 * casting leaves out. Its back button calls [onBack].
 */
@Composable
internal fun CastOptions(
    casting: CastState,
    setting: CastThroughPhone,
    throughPhone: Boolean,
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
            item { CastThroughPhoneRow(setting, throughPhone, R.string.cast_through_phone_detail) }
        }
        Group(
            heading =
                stringResource(
                    if (device == null) R.string.cast_while else R.string.cast_about_connection,
                ),
        ) {
            if (device != null) item { CastSecurity(device.kind, casting.verified) }
            // Through this device, both go on as when it plays itself.
            item(visible = !throughPhone) {
                Fact(
                    R.drawable.ic_fiber_manual_record_filled,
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

/**
 * How safe the connection to a device of [kind] is: encrypted, to a device that proved to be
 * genuine when [verified] is true, or that did not when it is false, null being not known; and
 * never encrypted to a DLNA one.
 */
@Composable
internal fun CastSecurity(kind: CastKind, verified: Boolean?) {
    when {
        kind == CastKind.Dlna ->
            Fact(R.drawable.ic_info_i, R.string.cast_kind_dlna, R.string.cast_dlna_open)
        verified == false ->
            Fact(R.drawable.ic_info_i, R.string.cast_kind_google, R.string.cast_not_verified)
        verified == true ->
            Fact(R.drawable.ic_shield, R.string.cast_verified, R.string.cast_encrypted)
        else -> Fact(R.drawable.ic_shield, R.string.cast_kind_google, R.string.cast_encrypted)
    }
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
