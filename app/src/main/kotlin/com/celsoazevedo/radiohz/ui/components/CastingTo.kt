package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.ui.format.isolated

/**
 * The device cast to, as every place that names it shows it: its [name], and whether what plays
 * goes to it [throughPhone], rather than being fetched by the device itself.
 */
data class CastingTo(val name: String, val throughPhone: Boolean) {
    @get:DrawableRes
    val icon: Int
        get() =
            if (throughPhone) R.drawable.ic_cast_through_device else R.drawable.ic_cast_connected

    /** What screen readers hear for it: the device, and what the icon says. */
    val label: String
        @Composable
        get() =
            stringResource(
                if (throughPhone) R.string.cast_button_on_through_phone
                else R.string.cast_button_on,
                isolated(name),
            )
}

/**
 * How what is loaded, [item], is cast to [device], which the player says is [sent] it so; null
 * while no device is. The player leaves [sent] null while it casts only until the relay knows what
 * it sends, so that is through the phone already, and the icon does not change once it is known.
 */
fun castingTo(device: CastDevice?, item: PlayerItem?, sent: CastSent?): CastingTo? = device?.let {
    CastingTo(it.name, throughPhone = item != null && sent != CastSent.FromStation)
}
