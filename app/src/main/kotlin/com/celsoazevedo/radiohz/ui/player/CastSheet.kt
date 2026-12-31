package com.celsoazevedo.radiohz.ui.player

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.playback.cast.CastFailure
import com.celsoazevedo.radiohz.playback.cast.CastKind
import com.celsoazevedo.radiohz.playback.cast.CastLink
import com.celsoazevedo.radiohz.playback.cast.CastOutput
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.playback.cast.phoneNetworks
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.ui.components.CastThroughPhoneMessage
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.LoadingRing
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.Sheet
import com.celsoazevedo.radiohz.ui.components.SideBySideOrElse
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.loading
import com.celsoazevedo.radiohz.ui.components.offersPause
import com.celsoazevedo.radiohz.ui.components.startOtherApp
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.separator
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.focusFromKeyboard
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import com.celsoazevedo.radiohz.ui.theme.startEdge
import java.text.Collator
import java.util.Locale

/** Android 17's permission to reach devices on the local network, in the nearby devices group. */
private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

private fun mayReachDevices(context: Context) =
    Build.VERSION.SDK_INT < 37 ||
        context.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/**
 * The Cast sheet of [cast], kept above the player's layouts so that it stays [open] when the window
 * changes from one to another, and whether the app is [allowed] to reach devices on the network.
 */
internal class CastSheetState(
    val cast: CastOutput,
    open: MutableState<Boolean>,
    allowed: MutableState<Boolean>,
    private val askPermission: () -> Unit,
) {
    var open by open

    val allowed by allowed

    /** The Cast button was tapped: opens the sheet, asking for the permission first if need be. */
    fun tapped() = if (allowed) open = true else askPermission()
}

/**
 * The state of the Cast sheet. The permission is asked for only when the button is tapped, and the
 * sheet opens on any answer: refused, it says what the permission is for. An answer given once the
 * activity was created again, as after a rotation, still arrives. The permission is read again
 * whenever the app comes back to the screen, so one given in the Android settings counts at once.
 */
@Composable
internal fun rememberCastSheet(cast: CastOutput): CastSheetState {
    val context = LocalContext.current
    val open = rememberSaveable { mutableStateOf(false) }
    val allowed = remember { mutableStateOf(mayReachDevices(context)) }
    val permission =
        rememberLauncherForActivityResult(RequestPermission()) {
            allowed.value = it
            open.value = true
        }
    LifecycleStartEffect(context) {
        allowed.value = mayReachDevices(context)
        onStopOrDispose {}
    }
    return remember(cast) {
        CastSheetState(cast, open, allowed) { permission.launch(LOCAL_NETWORK) }
    }
}

/**
 * The Cast button, which opens [sheet]; while casting it says, and names, the device, and whether
 * what Now playing shows, [state], goes to it through this device. Not there while Cast is off in
 * Settings.
 */
@Composable
internal fun CastButton(sheet: CastSheetState, state: NowPlayingState) {
    if (!LocalFeatures.current.cast) return
    val casting by sheet.cast.state.collectAsStateWithLifecycle()
    val castingTo = state.castingTo(casting.device)
    val label = castingTo?.label ?: stringResource(R.string.cast_button)
    IconButton(onClick = sheet::tapped, shapes = IconButtonDefaults.shapes()) {
        CrossfadeContent(castingTo?.icon ?: R.drawable.ic_cast) {
            Icon(painterResource(it), contentDescription = label)
        }
    }
}

/**
 * The chip on Now playing that names the device while the station plays on it, as [state] says it
 * is sent there, and opens [sheet]; gone, with its room, while the phone itself plays, as it does
 * whenever Cast is off in Settings: a device chosen elsewhere is then left at once.
 */
@Composable
internal fun CastChip(sheet: CastSheetState, state: NowPlayingState) {
    val casting by sheet.cast.state.collectAsStateWithLifecycle()
    val cast = LocalFeatures.current.cast
    ShownWhileKnown(state.castingTo(casting.device)?.takeIf { cast }) { castingTo ->
        val label = castingTo.label
        // The room of a touch target, which its container is lower than.
        Box(Modifier.padding(top = 8.dp)) {
            AssistChip(
                onClick = sheet::tapped,
                label = { Text(castingTo.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                    CrossfadeContent(castingTo.icon) {
                        Icon(
                            painterResource(it),
                            contentDescription = null,
                            modifier = Modifier.size(AssistChipDefaults.IconSize),
                        )
                    }
                },
                colors =
                    AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        leadingIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                border = null,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
    }
}

/**
 * The Cast sheet over Now playing while [sheet] is open: a card with the station and where it
 * plays, with the device's volume, Pause and Stop casting while casting; what failed, if anything;
 * the devices to cast to or move to; and the way to the options, a page of the sheet
 * ([CastOptions]). [state] is what Now playing shows.
 */
@Composable
internal fun CastSheetWhenOpen(
    state: NowPlayingState?,
    model: NowPlayingViewModel,
    sheet: CastSheetState,
) {
    CastThroughPhoneMessage(model.castThroughPhone)
    if (!sheet.open) return
    if (!LocalFeatures.current.cast) {
        // Switched off under the open sheet, by a backup imported meanwhile: it closes for good.
        SideEffect { sheet.open = false }
        return
    }
    val casting by sheet.cast.state.collectAsStateWithLifecycle()
    // Nothing shows before the settings are read, so that no switch moves as they arrive.
    val throughPhone = model.castThroughPhone.on.collectAsStateWithLifecycle().value ?: return
    val sound = model.castThroughPhone.sound.collectAsStateWithLifecycle().value ?: return
    // The device last chosen while the sheet was open, by its name: casting that ended while it
    // was closed was told of in a message, and the sheet tells of what ended while it was open.
    var chosenHere by rememberSaveable { mutableStateOf<String?>(null) }
    casting.device?.let { SideEffect { chosenHere = it.name } }
    var onOptions by rememberSaveable { mutableStateOf(false) }

    val close = { sheet.open = false }
    // Back and Escape go up a level: from the options to the devices, as the page's back button
    // does, and from the devices out of the sheet.
    val up = { if (onOptions) onOptions = false else close() }
    Sheet(
        stringResource(if (onOptions) R.string.cast_options else R.string.cast_title),
        onDismissRequest = close,
        onEscape = up,
        dragHandle = true,
    ) {
        BackHandler(enabled = onOptions) { up() }
        if (onOptions) {
            CastOptions(
                casting,
                model.castThroughPhone,
                throughPhone,
                state?.castingTo(casting.device)?.throughPhone ?: throughPhone,
                sound,
                state?.castSent,
                (state?.item as? PlayerItem.LiveStation)?.station,
                state?.streamFormat,
                onBack = up,
            )
        } else {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.pageMargin),
            ) {
                StationCard(casting, state, sheet.cast, model::playOrPause, close)
                Problem(problemOf(casting, state, throughPhone, chosenHere)) {
                    model.castThroughPhone.set(true)
                }
                Devices(sheet, casting) {
                    chosenHere = it.name
                    sheet.cast.choose(it)
                }
                Group {
                    item {
                        ListRow(
                            headline = stringResource(R.string.cast_options),
                            supporting =
                                stringResource(
                                    if (casting.verified == false) R.string.cast_not_verified
                                    else R.string.cast_options_summary,
                                ),
                            leading = { TonalIcon(R.drawable.ic_info_i) },
                            trailing = {
                                Icon(
                                    painterResource(R.drawable.ic_chevron_right),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            onClick = { onOptions = true },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The card at the sheet's top: the station's logo and name, and where it plays, from the [state]
 * Now playing shows; under them while [casting], the device's volume, Play or Pause, and Stop
 * casting, which leaves the device and calls [onLeft].
 */
@Composable
private fun StationCard(
    casting: CastState,
    state: NowPlayingState?,
    cast: CastOutput,
    onPlayPause: () -> Unit,
    onLeft: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    Surface(
        color = colours.primaryContainer,
        contentColor = colours.onPrimaryContainer,
        shape = MaterialTheme.shapes.largeIncreased,
        modifier =
            Modifier.fillMaxWidth().padding(horizontal = LocalWindowLayout.current.groupMargin),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                state?.item?.station?.let {
                    StationLogo(it, Modifier.size(Dimens.stationRowLogo))
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    state?.item?.station?.let {
                        Text(
                            it.name,
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = startEdge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    WhereItPlays(casting, state)
                }
                CrossfadeContent(state?.castingTo(casting.device), contentKey = { it?.icon }) {
                    if (it != null) {
                        Icon(
                            painterResource(it.icon),
                            // The line beside it names the device, but does not say this.
                            contentDescription = if (it.throughPhone) it.label else null,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
            ShownWhileKnown(casting.volume) { Volume(it, cast::setVolume) }
            AnimatedVisibility(
                casting.device != null,
                enter = Motion.expand,
                exit = Motion.collapse,
            ) {
                CardButtons(
                    offersPause = state?.status?.offersPause == true,
                    onPlayPause = onPlayPause,
                    onStop = {
                        cast.leave()
                        onLeft()
                    },
                )
            }
        }
    }
}

/**
 * Where the station plays, or how the connection to the device is, on the card: a polite live
 * region, always there, so that screen readers announce each change, which replaces the last in
 * place. With a loading ring while something is under way.
 */
@Composable
private fun WhereItPlays(casting: CastState, state: NowPlayingState?) {
    val status = state?.status
    val device = casting.device
    val text =
        if (device == null) {
            stringResource(
                when (status) {
                    PlayerStatus.Playing -> R.string.cast_playing_here
                    PlayerStatus.Paused -> R.string.cast_paused_here
                    else -> R.string.cast_here
                },
            )
        } else {
            stringResource(
                when {
                    casting.link == CastLink.Connecting -> R.string.cast_connecting_to
                    casting.link == CastLink.Reconnecting -> R.string.cast_reconnecting_to
                    status == PlayerStatus.Playing -> R.string.cast_playing_on
                    status == PlayerStatus.Paused -> R.string.cast_paused_on
                    else -> R.string.cast_connected_to
                },
                isolated(device.name),
            )
        }
    val underWay = device != null && (casting.link != CastLink.Connected || status?.loading == true)
    FadeThroughContent(
        Line(text, underWay),
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        resize = true,
    ) { shown ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (shown.underWay) {
                // The text says what is under way, so the ring itself is not read.
                LoadingRing(LocalContentColor.current, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(shown.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A line of the card, with a loading ring while what it says is [underWay]. */
private data class Line(val text: String, val underWay: Boolean)

/**
 * Play or Pause, and Stop casting, side by side where their words fit and one above the other
 * otherwise, in the card's own two colours.
 */
@Composable
private fun CardButtons(offersPause: Boolean, onPlayPause: () -> Unit, onStop: () -> Unit) {
    val onCard = MaterialTheme.colorScheme.onPrimaryContainer
    val button: @Composable (Int, Modifier) -> Unit = { index, modifier ->
        if (index == 0) {
            Button(
                onClick = onPlayPause,
                shapes = ButtonDefaults.shapes(),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = onCard,
                        contentColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                contentPadding = ButtonDefaults.ContentPadding,
                modifier = modifier,
            ) {
                Icon(
                    painterResource(
                        if (offersPause) R.drawable.ic_pause_filled
                        else R.drawable.ic_play_arrow_filled,
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(if (offersPause) R.string.pause else R.string.play))
            }
        } else {
            OutlinedButton(
                onClick = onStop,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = onCard),
                border = BorderStroke(1.dp, onCard),
                contentPadding = ButtonDefaults.ContentPadding,
                modifier = modifier,
            ) {
                Text(stringResource(R.string.cast_stop_casting), textAlign = TextAlign.Center)
            }
        }
    }
    SideBySideOrElse(
        count = 2,
        // Measured at the width of its label on one line, as the sleep timer's buttons are.
        item = { button(it, Modifier.width(IntrinsicSize.Max)) },
        gap = ButtonGap,
        modifier = Modifier.padding(top = 8.dp),
        sideBySide = {
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
                repeat(2) { button(it, Modifier.weight(1f)) }
            }
        },
        otherwise = {
            Column(verticalArrangement = Arrangement.spacedBy(ButtonGap)) {
                repeat(2) { button(it, Modifier.fillMaxWidth()) }
            }
        },
    )
}

/** The space between the card's two buttons. */
private val ButtonGap = 8.dp

/** Has [cast] look for devices while the sheet that lists them is on screen. */
@Composable
private fun SearchWhileShown(cast: CastOutput) {
    LifecycleStartEffect(cast) {
        cast.search(true)
        onStopOrDispose { cast.search(false) }
    }
}

/** Whether a VPN is on, looked at once each time [failed] turns true. */
@Composable
private fun vpnOnWhen(failed: Boolean): Boolean {
    val context = LocalContext.current
    return remember(failed) { failed && phoneNetworks(context).orEmpty().any { it.isVpn } }
}

/** What went wrong, to be told of under the card: with [hint], what may help. */
private data class CastProblem(
    val text: String,
    val hint: String? = null,
    /** Whether playing through the phone may help, which the problem then offers. */
    val offersThroughPhone: Boolean = false,
)

/**
 * What went wrong, if anything: casting to the device [chosenHere] failed, with what a VPN may have
 * to do with it; or the device could not play the station, which the phone may convert for it where
 * the device fetched it itself. With Settings' choice to play [throughPhone] on, only Now playing
 * tells of the error.
 */
@Composable
private fun problemOf(
    casting: CastState,
    state: NowPlayingState?,
    throughPhone: Boolean,
    chosenHere: String?,
): CastProblem? {
    val device = casting.device
    val vpnOn = vpnOnWhen(casting.failure == CastFailure.CouldNotConnect)
    return when {
        device != null -> {
            val offers = state?.castSent == CastSent.FromStation
            CastProblem(
                    stringResource(R.string.cast_could_not_play, isolated(device.name)),
                    if (offers) stringResource(R.string.cast_could_not_play_hint) else null,
                    offersThroughPhone = offers,
                )
                .takeIf {
                    !throughPhone &&
                        casting.link == CastLink.Connected &&
                        state?.status == PlayerStatus.Error &&
                        state.item is PlayerItem.LiveStation
                }
        }
        chosenHere == null -> null
        casting.failure == CastFailure.CouldNotConnect ->
            CastProblem(
                stringResource(R.string.cast_could_not_connect_to, isolated(chosenHere)),
                if (vpnOn) stringResource(R.string.cast_vpn) else null,
            )
        casting.failure == CastFailure.ConnectionLost ->
            CastProblem(stringResource(R.string.cast_connection_to_lost, isolated(chosenHere)))
        else -> null
    }
}

/**
 * The [problem] under the card, in a polite live region that is always there, so that screen
 * readers announce it as it comes. Its button calls [playThroughPhone].
 */
@Composable
private fun Problem(problem: CastProblem?, playThroughPhone: () -> Unit) {
    FadeThroughContent(
        problem,
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        resize = true,
    ) { shown ->
        if (shown != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = MaterialTheme.shapes.largeIncreased,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = LocalWindowLayout.current.groupMargin)
                        .padding(top = 8.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(shown.text, style = MaterialTheme.typography.titleSmall)
                    shown.hint?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (shown.offersThroughPhone) {
                        val onCard = LocalContentColor.current
                        OutlinedButton(
                            onClick = playThroughPhone,
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = onCard),
                            border = BorderStroke(1.dp, onCard),
                            contentPadding = ButtonDefaults.ContentPadding,
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Text(
                                stringResource(R.string.cast_through_phone),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The devices found, each of which [choose] casts to, or moves to from the one cast to; while there
 * is none, what they need to be found; or, without the permission to find them, the way to the
 * Android settings. A recording goes on through this device on the device chosen.
 */
@Composable
private fun Devices(
    sheet: CastSheetState,
    casting: CastState,
    choose: (CastDevice) -> Unit,
) {
    val castTo = casting.device
    if (!sheet.allowed) {
        if (castTo == null) {
            Note(R.string.cast_permission)
            OpenAppSettings()
        }
        return
    }
    SearchWhileShown(sheet.cast)
    val label = stringResource(R.string.cast_choose)
    val found by sheet.cast.devices.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val others =
        remember(found, castTo, locale) {
            val others = found.filterNot { it.id == castTo?.id && it.kind == castTo.kind }
            devicesByName(others, locale)
        }
    // Without Google Play services the devices found, if any, are DLNA's alone, so the app does not
    // promise to find one.
    val withoutGoogle = casting.failure == CastFailure.NotAvailable
    if (withoutGoogle) Note(R.string.cast_not_available)
    val looking = castTo == null && !withoutGoogle
    if (others.isNotEmpty() || looking) {
        Group(
            heading =
                stringResource(if (castTo == null) R.string.cast_to else R.string.cast_move_to),
        ) {
            others.forEach { device ->
                item {
                    ListRow(
                        headline = device.name,
                        supporting = deviceDetails(device, locale),
                        leading = { TonalIcon(device.icon) },
                        onClick = { choose(device) },
                        onClickLabel = label,
                    )
                }
            }
            if (others.isEmpty()) {
                item {
                    ListRow(
                        headline = stringResource(R.string.cast_searching),
                        supporting = stringResource(R.string.cast_none_yet),
                        leading = {
                            Box(Modifier.size(Dimens.listRowLogo), Alignment.Center) {
                                LoadingRing(
                                    MaterialTheme.colorScheme.primary,
                                    Modifier.size(24.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
        if (looking && others.isNotEmpty()) StillLooking()
    }
}

/** Under the devices found, while the app looks for more. */
@Composable
private fun StillLooking() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.padding(horizontal = Dimens.pageMargin + LocalWindowLayout.current.groupMargin)
                .padding(top = 8.dp, bottom = 4.dp),
    ) {
        LoadingRing(MaterialTheme.colorScheme.primary, Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.cast_searching_more),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What stands for the device: what it is, where it says, and casting otherwise. */
internal val CastDevice.icon: Int
    get() =
        when (hasScreen) {
            true -> R.drawable.ic_tv
            false -> R.drawable.ic_speaker
            null -> R.drawable.ic_cast
        }

/** [devices] in the alphabetical order of [locale], the two kinds of one name side by side. */
private fun devicesByName(devices: List<CastDevice>, locale: Locale): List<CastDevice> {
    val collator = Collator.getInstance(locale)
    return devices.sortedWith(
        Comparator<CastDevice> { a, b -> collator.compare(a.name, b.name) }
            .thenBy { it.kind }
            .thenBy { it.id },
    )
}

/**
 * The line under a device's name: its model, where known, and how the app speaks to it, which tells
 * apart a television listed twice.
 */
@Composable
private fun deviceDetails(device: CastDevice, locale: Locale): String {
    val kind =
        stringResource(
            when (device.kind) {
                CastKind.Chromecast -> R.string.cast_kind_google
                CastKind.Dlna -> R.string.cast_kind_dlna
            },
        )
    return listOfNotNull(device.model?.takeIf { it.isNotBlank() }, kind).joinToString(
        separator(locale),
    ) {
        isolated(it, locale)
    }
}

/** Opens the app's page in the Android settings, where a permission refused for good is given. */
@Composable
private fun OpenAppSettings() {
    val context = LocalContext.current
    PageButton(
        stringResource(R.string.cast_open_android_settings),
        onClick = {
            startOtherApp(
                context,
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ),
            )
        },
        colors = ButtonDefaults.filledTonalButtonColors(),
        top = 8.dp,
    )
}

/** [content] for [value] while it is not null, opening and closing its room. */
@Composable
internal fun <T : Any> ShownWhileKnown(value: T?, content: @Composable (T) -> Unit) {
    val last = rememberLastNonNull(value)
    AnimatedVisibility(value != null, enter = Motion.expand, exit = Motion.collapse) {
        if (last != null) content(last)
    }
}

/**
 * The device's [volume], from 0 to 1, as a slider on the card. The thumb follows the finger;
 * [onSet] is called once it is let go, so that the device is not sent every step on the way.
 */
@Composable
private fun Volume(volume: Float, onSet: (Float) -> Unit) {
    val label = stringResource(R.string.cast_volume)
    val onCard = LocalContentColor.current
    var dragged by remember { mutableStateOf<Float?>(null) }
    val slider = rememberSliderState()
    slider.value = dragged ?: volume
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        // The slider names it.
        Icon(painterResource(R.drawable.ic_volume_up), contentDescription = null)
        Spacer(Modifier.width(12.dp))
        Slider(
            state = slider,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let(onSet)
                dragged = null
            },
            colors =
                SliderDefaults.colors(
                    thumbColor = onCard,
                    activeTrackColor = onCard,
                    inactiveTrackColor = onCard.copy(alpha = 0.24f),
                ),
            modifier = Modifier.focusFromKeyboard().semantics { contentDescription = label },
        )
    }
}

/** A line of explanation in the sheet, in line with the text in its cards. */
@Composable
private fun Note(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.padding(horizontal = Dimens.pageMargin + LocalWindowLayout.current.groupMargin)
                .padding(top = 8.dp),
    )
}
