package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.ui.components.AddressDialog
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * The form of a station the user adds, or edits with [destination]'s station
 * (docs/features/settings-and-menu.md, add a station): under "Station", a group of its fields,
 * Name, Stream address and Website, with the stream address's line under the group; under "Logo
 * (optional)", a group of the logo as it will look ([LogoCard]), then the rows From this device,
 * which opens the photo picker, and From the web, which opens a window for its web address
 * ([AddressDialog]); then Save. While the address is tried, Save shows it and waits. A question
 * about the address offers Edit and Save anyway. Once saved, the frame says so and the page closes.
 */
@Composable
fun StationFormScreen(
    model: StationFormViewModel,
    destination: Destination.StationForm,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.applicationContext.contentResolver
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) model.useImage(ImageDecoder.createSource(resolver, uri))
        }
    val frame = LocalAddStation.current
    var fromWeb by rememberSaveable { mutableStateOf(false) }

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)

    (state.step as? FormStep.Saved)?.let { saved ->
        LaunchedEffect(saved) {
            frame?.saved(saved.name, saved.added)
            navigator.back()
            // The form of a station to add is opened only from Add a station, right over it, and
            // leaves with it (Destination.isOpenedFrom): both close, so the flow ends on the page
            // Add a station was opened from.
            if (destination.stationId == null) navigator.back()
        }
    }

    val adding = destination.stationId == null
    val title =
        if (adding) stringResource(R.string.menu_add_station)
        else stringResource(R.string.station_form_edit_title)
    SubPage(destination, title, navigator::back) { padding ->
        if (state.unread) {
            ErrorState(
                stringResource(R.string.station_form_unread),
                onRetry = model::retry,
                Modifier.fillMaxSize().padding(padding),
            )
            return@SubPage
        }
        if (!state.loaded) return@SubPage
        val wrong = state.wrong
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group(heading = stringResource(R.string.station_form_station)) {
                item {
                    FormTextField(
                        value = state.name,
                        onValueChange = model::setName,
                        label = stringResource(R.string.station_form_name),
                        icon = R.drawable.ic_radio,
                        error =
                            stringResource(R.string.station_form_name_missing).takeIf {
                                FormField.Name in wrong
                            },
                        keyboard =
                            KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next,
                            ),
                    )
                }
                item {
                    FormTextField(
                        value = state.streamAddress,
                        onValueChange = model::setStreamAddress,
                        label = stringResource(R.string.station_form_stream),
                        icon = R.drawable.ic_link,
                        error = addressError(FormField.StreamAddress in wrong),
                        keyboard = ADDRESS_KEYBOARD,
                    )
                }
                item {
                    FormTextField(
                        value = state.website,
                        onValueChange = model::setWebsite,
                        label = stringResource(R.string.station_form_website),
                        icon = R.drawable.ic_public,
                        error = addressError(FormField.Website in wrong),
                        keyboard = ADDRESS_KEYBOARD.copy(imeAction = ImeAction.Done),
                    )
                }
            }
            GroupNote(AnnotatedString(stringResource(R.string.station_form_stream_detail)))

            val open = stringResource(R.string.settings_open)
            Group(heading = stringResource(R.string.station_form_logo_heading)) {
                item { LogoCard(state, onRemove = model::removeLogo) }
                item {
                    ListRow(
                        headline = stringResource(R.string.station_form_from_device),
                        leading = { TonalIcon(R.drawable.ic_folder) },
                        onClick = {
                            openPicker(model::noPicker) {
                                picker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                                    ),
                                )
                            }
                        },
                        onClickLabel = open,
                    )
                }
                item {
                    ListRow(
                        headline = stringResource(R.string.station_form_from_web),
                        leading = { TonalIcon(R.drawable.ic_link) },
                        onClick = { fromWeb = true },
                        onClickLabel = open,
                    )
                }
            }

            PageButton(
                label =
                    if (adding) stringResource(R.string.station_form_save_station)
                    else stringResource(R.string.station_form_save),
                onClick = model::save,
                busy = if (state.step == FormStep.Checking) ({ TryingTheAddress() }) else null,
            )
        }
    }

    if (fromWeb) {
        AddressDialog(
            title = stringResource(R.string.station_form_web_title),
            label = stringResource(R.string.station_form_logo_address),
            initial = state.logoAddress,
            error = stringResource(R.string.station_form_address_wrong),
            confirmLabel = stringResource(R.string.station_form_use),
            onConfirm = { address ->
                model.useLogoAddress(address)
                fromWeb = false
            },
            onDismiss = { fromWeb = false },
        )
    }

    when (val step = state.step) {
        is FormStep.SameAddress ->
            ConfirmDialog(
                title = stringResource(R.string.station_form_same_address_title),
                text = stringResource(R.string.station_form_same_address_text, isolated(step.name)),
                confirmLabel = stringResource(R.string.station_form_save_anyway),
                onConfirm = model::saveAnyway,
                onDismiss = model::edit,
                dismissLabel = stringResource(R.string.station_form_edit),
            )
        FormStep.Unplayable ->
            ConfirmDialog(
                title = stringResource(R.string.station_form_unplayable_title),
                text = stringResource(R.string.station_form_unplayable_text),
                confirmLabel = stringResource(R.string.station_form_save_anyway),
                onConfirm = model::saveAnyway,
                onDismiss = model::edit,
                dismissLabel = stringResource(R.string.station_form_edit),
            )
        else -> {}
    }
}

/** The keyboard of an address field: one for web addresses, moving on to the next field. */
private val ADDRESS_KEYBOARD =
    KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)

/** "Enter an address that starts with http:// or https://." when [wrong], or null. */
@Composable
private fun addressError(wrong: Boolean): String? =
    if (wrong) stringResource(R.string.station_form_address_wrong) else null

/**
 * One field of the form, an item of the station's group: Material's filled field with [label] and
 * [icon] at its start, one line, drawn on the item's colour; its line under the text shows only
 * while it has the focus or an [error], in the accent or the error colour. Under the text, the
 * [error] when there is one, in the error colour, which TalkBack reads with the field.
 */
@Composable
private fun FormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    @DrawableRes icon: Int,
    error: String?,
    keyboard: KeyboardOptions,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = keyboard,
        // The item gives the shape and the colour.
        shape = RectangleShape,
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * The station's logo as it will look, the item of the logo's group, read as one item: the logo, at
 * [LogoSize] in a logo's rounded shape, "Logo", and under it what the logo is: where it shows while
 * there is none, "Image from this device", or the web address, in at most two lines. While there is
 * a logo, the item ends in Remove logo ([onRemove]), an icon button with its label, read after it.
 */
@Composable
private fun LogoCard(state: StationFormState, onRemove: () -> Unit) {
    val line =
        when {
            state.image != null -> stringResource(R.string.station_form_logo_image)
            state.logoAddress.isNotEmpty() -> state.logoAddress
            else -> stringResource(R.string.station_form_logo_none)
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier.fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = Dimens.iconButtonEnd),
    ) {
        StationLogo(preview(state), Modifier.size(LogoSize))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.station_form_logo),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (state.image != null || state.logoAddress.isNotEmpty()) {
            IconButton(onClick = onRemove, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.station_form_remove_logo),
                )
            }
        }
    }
}

/** The logo in its card: large enough to show it as it will look. */
private val LogoSize = 72.dp

/**
 * In Save's place while the address is tried: "Trying the address" with a loading indicator, read
 * by TalkBack as it appears.
 */
@Composable
private fun TryingTheAddress() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    ) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Text(
            stringResource(R.string.station_form_checking),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/**
 * The station the form describes, for its logo: the image from the device, or the web address,
 * which the logo store fetches as it would once the station is saved. Only the logo goes in, so
 * that typing in the fields does not ask for the logo again.
 */
private fun preview(state: StationFormState) =
    Station(
        id = "",
        name = "",
        url = "",
        urlResolved = "",
        homepage = "",
        favicon = state.image ?: state.logoAddress,
        tags = "",
        countryCode = "",
        state = "",
        codec = "",
        bitrate = 0,
        hls = false,
        source = StationSource.Own,
    )
