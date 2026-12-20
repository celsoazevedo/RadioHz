package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * The form of a station the user adds, or edits with [destination]'s station
 * (docs/features/settings-and-menu.md, add a station): under "Station", a group of its fields,
 * Name, Stream address and Website, with the stream address's line under the group; under "Logo
 * (optional)", the logo's group ([LogoGroup]): the logo as it will look, then the rows From this
 * device, which opens the photo picker, and From the web, which opens a window for its web address;
 * then Save. While the address is tried, Save shows it and waits. A question about the address
 * offers Edit and Save anyway. Once saved, the frame says so and the page closes.
 */
@Composable
fun StationFormScreen(
    model: StationFormViewModel,
    destination: Destination.StationForm,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)

    ClosesOnceSaved(state.step) {
        navigator.back()
        // The form of a station to add is opened only from Add a station, right over it, and
        // leaves with it (Destination.isOpenedFrom): both close, so the flow ends on the page Add a
        // station was opened from.
        if (destination.stationId == null) navigator.back()
    }

    val adding = destination.stationId == null
    val title =
        if (adding) stringResource(R.string.menu_add_station)
        else stringResource(R.string.station_form_edit_title)
    StationFormPage(destination, title, navigator::back, state.unread, state.loaded, model::retry) {
        val wrong = state.wrong
        Group(heading = stringResource(R.string.station_form_station)) {
            item {
                NameField(
                    value = state.name,
                    onValueChange = model::setName,
                    error =
                        stringResource(R.string.station_form_name_missing).takeIf {
                            FormField.Name in wrong
                        },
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
                WebsiteField(
                    value = state.website,
                    onValueChange = model::setWebsite,
                    wrong = FormField.Website in wrong,
                )
            }
        }
        GroupNote(AnnotatedString(stringResource(R.string.station_form_stream_detail)))

        LogoGroup(
            logo = logoPreview(state.image ?: state.logoAddress),
            line =
                when {
                    state.image != null -> stringResource(R.string.station_form_logo_image)
                    state.logoAddress.isNotEmpty() -> state.logoAddress
                    else -> stringResource(R.string.station_form_logo_none)
                },
            logoAddress = state.logoAddress,
            onImage = model::useImage,
            onNoPicker = model::noPicker,
            onLogoAddress = model::useLogoAddress,
            action =
                if (state.image != null || state.logoAddress.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = model::removeLogo,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription =
                                    stringResource(R.string.station_form_remove_logo),
                            )
                        }
                    }
                } else null,
        )

        PageButton(
            label =
                if (adding) stringResource(R.string.station_form_save_station)
                else stringResource(R.string.station_form_save),
            onClick = model::save,
            busy = if (state.step == FormStep.Checking) ({ TryingTheAddress() }) else null,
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
