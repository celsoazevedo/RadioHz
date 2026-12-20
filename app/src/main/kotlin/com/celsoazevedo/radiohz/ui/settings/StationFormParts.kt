package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.ui.components.AddressDialog
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.Dimens

/*
 * The parts that a station's form and the Edit station page share
 * (docs/features/settings-and-menu.md, the form, and the Edit station page).
 */

/**
 * The frame of a station's form and of the Edit station page: [title] in the header, with Back
 * ([onBack]), over [content], a column that scrolls, once the station is [loaded]. A station that
 * could not be read ([unread]) shows "Could not read this station" with Retry ([onRetry]) in its
 * place.
 */
@Composable
internal fun StationFormPage(
    destination: Destination,
    title: String,
    onBack: () -> Unit,
    unread: Boolean,
    loaded: Boolean,
    onRetry: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    SubPage(destination, title, onBack) { padding ->
        if (unread) {
            ErrorState(
                stringResource(R.string.station_form_unread),
                onRetry = onRetry,
                Modifier.fillMaxSize().padding(padding),
            )
            return@SubPage
        }
        if (!loaded) return@SubPage
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
            content = content,
        )
    }
}

/**
 * Once [step] is [FormStep.Saved], the frame says so, as [AddStationFrame.saved] does, and [close]
 * closes the page.
 */
@Composable
internal fun ClosesOnceSaved(step: FormStep, close: () -> Unit) {
    val frame = LocalAddStation.current
    (step as? FormStep.Saved)?.let { saved ->
        LaunchedEffect(saved) {
            frame?.saved(saved.name, saved.added)
            close()
        }
    }
}

/**
 * The Name field, an item of the station's group, with its [error] and, without one, its
 * [supporting] line under it, and [trailing] at its end ([FormTextField]).
 */
@Composable
internal fun NameField(
    value: String,
    onValueChange: (String) -> Unit,
    error: String? = null,
    supporting: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    FormTextField(
        value = value,
        onValueChange = onValueChange,
        label = stringResource(R.string.station_form_name),
        icon = R.drawable.ic_radio,
        error = error,
        keyboard =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
        supporting = supporting,
        trailing = trailing,
    )
}

/**
 * The Website (optional) field, an item of the station's group, the last: "Enter an address that
 * starts with http:// or https://." under it when [wrong], otherwise its [supporting] line, and
 * [trailing] at its end ([FormTextField]).
 */
@Composable
internal fun WebsiteField(
    value: String,
    onValueChange: (String) -> Unit,
    wrong: Boolean,
    supporting: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    FormTextField(
        value = value,
        onValueChange = onValueChange,
        label = stringResource(R.string.station_form_website),
        icon = R.drawable.ic_public,
        error = addressError(wrong),
        keyboard = ADDRESS_KEYBOARD.copy(imeAction = ImeAction.Done),
        supporting = supporting,
        trailing = trailing,
    )
}

/** The keyboard of an address field: one for web addresses, moving on to the next field. */
internal val ADDRESS_KEYBOARD =
    KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)

/** "Enter an address that starts with http:// or https://." when [wrong], or null. */
@Composable
internal fun addressError(wrong: Boolean): String? =
    if (wrong) stringResource(R.string.station_form_address_wrong) else null

/**
 * One field of the form, an item of the station's group: Material's filled field with [label] and
 * [icon] at its start, one line, drawn on the item's colour; its line under the text shows only
 * while it has the focus or an [error], in the accent or the error colour. Under the text, the
 * [error] when there is one, in the error colour, which TalkBack reads with the field; otherwise
 * the [supporting] line, if any, in the secondary text colour. [trailing], such as the Edit station
 * page's reset button, stands at its end, read after it.
 */
@Composable
internal fun FormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    @DrawableRes icon: Int,
    error: String?,
    keyboard: KeyboardOptions,
    supporting: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        trailingIcon = trailing,
        isError = error != null,
        supportingText = (error ?: supporting)?.let { { Text(it) } },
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
 * Under "Logo (optional)", the logo's group: the logo's card ([LogoCard]) showing [logo], the
 * station as it will look, with its [line], in the accent colour when [lineAccent], and [action] at
 * its end; then From this device, which opens the photo picker and gives the image chosen to
 * [onImage], or calls [onNoPicker] on a phone with none, and From the web, which opens a window for
 * the logo's web address ([AddressDialog]), holding [logoAddress], and gives the address it accepts
 * to [onLogoAddress].
 */
@Composable
internal fun LogoGroup(
    logo: Station,
    line: String,
    logoAddress: String,
    onImage: (ImageDecoder.Source) -> Unit,
    onNoPicker: () -> Unit,
    onLogoAddress: (String) -> Unit,
    lineAccent: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) onImage(ImageDecoder.createSource(resolver, uri))
        }
    var fromWeb by rememberSaveable { mutableStateOf(false) }

    val open = stringResource(R.string.settings_open)
    Group(heading = stringResource(R.string.station_form_logo_heading)) {
        item { LogoCard(logo, line, lineAccent, action) }
        item {
            ListRow(
                headline = stringResource(R.string.station_form_from_device),
                leading = { TonalIcon(R.drawable.ic_folder) },
                onClick = {
                    openPicker(onNoPicker) {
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

    if (fromWeb) {
        AddressDialog(
            title = stringResource(R.string.station_form_web_title),
            label = stringResource(R.string.station_form_logo_address),
            initial = logoAddress,
            error = stringResource(R.string.station_form_address_wrong),
            confirmLabel = stringResource(R.string.station_form_use),
            onConfirm = { address ->
                onLogoAddress(address)
                fromWeb = false
            },
            onDismiss = { fromWeb = false },
        )
    }
}

/**
 * The station's logo as it will look, the item of the logo's group, read as one item: [logo]'s
 * logo, at [LogoSize] in a logo's rounded shape, "Logo", and under it [line], what the logo is, in
 * at most two lines, in the accent colour when [lineAccent]. [action], an icon button with its
 * label, such as Remove logo, ends the item, read after it.
 */
@Composable
private fun LogoCard(
    logo: Station,
    line: String,
    lineAccent: Boolean,
    action: (@Composable () -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier.fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = Dimens.iconButtonEnd),
    ) {
        StationLogo(logo, Modifier.size(LogoSize))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.station_form_logo),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color =
                    if (lineAccent) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        action?.invoke()
    }
}

/** The logo in its card: large enough to show it as it will look. */
private val LogoSize = 72.dp

/**
 * A station with [favicon] as its logo, for the logo's card: the logo store fetches a web address
 * as it would once the station is saved. Only the logo, and the [id] that gives the colour behind
 * the radio icon while there is none, go in, so that typing in the fields does not ask for the logo
 * again.
 */
internal fun logoPreview(favicon: String, id: String = "") =
    Station(
        id = id,
        name = "",
        url = "",
        urlResolved = "",
        homepage = "",
        favicon = favicon,
        tags = "",
        countryCode = "",
        state = "",
        codec = "",
        bitrate = 0,
        hls = false,
        source = StationSource.Own,
    )
