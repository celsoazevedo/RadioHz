package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.format.sourcesValue
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/**
 * Edit station, for [destination]'s station from radio-browser or the Icecast directory
 * (docs/features/settings-and-menu.md, edit station): the station form's frame and parts without
 * Stream address. At the top, a line saying where the station comes from; under "Station", Name and
 * Website; under "Logo (optional)", the logo's group ([LogoGroup]); then Save, and while the
 * station has an edit, Use Radio Browser's details. A field that differs from the source's shows
 * the source's value under it and a reset button at its end ([ResetButton]); the logo's card ends
 * in one while the logo differs. Once saved, the frame says so and the page closes.
 */
@Composable
fun StationEditScreen(
    model: StationEditViewModel,
    destination: Destination.EditStation,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    state.removed?.let { RemovedMessage(it, model) }
    ClosesOnceSaved(state.step, navigator::back)

    StationFormPage(
        destination,
        stringResource(R.string.edit_station),
        navigator::back,
        state.unread,
        state.loaded,
        model::retry,
    ) {
        val original = state.original ?: return@StationFormPage
        val words = SourceWords.of(original.source)
        GroupNote(AnnotatedString(stringResource(words.from)))

        Group(heading = stringResource(R.string.station_form_station)) {
            item {
                NameField(
                    value = state.name,
                    onValueChange = model::setName,
                    supporting =
                        sourceLine(original.source, original.name).takeIf { state.nameDiffers },
                    trailing =
                        if (state.nameDiffers) {
                            { ResetButton(words.useName, model::useSourceName) }
                        } else null,
                )
            }
            item {
                WebsiteField(
                    value = state.website,
                    onValueChange = model::setWebsite,
                    wrong = state.websiteWrong,
                    supporting =
                        sourceLine(original.source, original.homepage).takeIf {
                            state.websiteDiffers
                        },
                    trailing =
                        if (state.websiteDiffers) {
                            { ResetButton(words.useWebsite, model::useSourceWebsite) }
                        } else null,
                )
            }
        }

        LogoGroup(
            logo = logoPreview(state.image ?: state.logoAddress, original.id),
            line =
                when {
                    state.image != null -> stringResource(R.string.station_form_logo_image)
                    state.logoAddress.isNotEmpty() -> state.logoAddress
                    else -> stringResource(words.logoNone)
                },
            logoAddress = state.logoAddress,
            onImage = model::useImage,
            onNoPicker = model::noPicker,
            onLogoAddress = model::useLogoAddress,
            lineAccent = state.logoDiffers,
            action =
                if (state.logoDiffers) {
                    { ResetButton(words.useLogo, model::useSourceLogo) }
                } else null,
        )

        PageButton(label = stringResource(R.string.station_form_save), onClick = model::save)
        if (state.edited) {
            PageButton(
                label = stringResource(words.useDetails),
                onClick = model::useSourceDetails,
                colors = ButtonDefaults.textButtonColors(),
                top = 8.dp,
            )
        }
    }
}

/**
 * The line under a field that differs from the source's ([sourcesValue]): "Radio Browser: Riverside
 * FM", or "Radio Browser: none" when the source has no [value].
 */
@Composable
private fun sourceLine(source: StationSource, value: String): String =
    sourcesValue(
        LocalResources.current,
        source,
        value,
        LocalConfiguration.current.locales[0],
    )

/**
 * The reset button at the end of a field or the logo's card that differs from the source's: an icon
 * button, `ic_restart_alt` in the secondary text colour, read as [label], such as "Use Radio
 * Browser's name", that puts the source's value back ([onClick]).
 */
@Composable
private fun ResetButton(@StringRes label: Int, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        // As a field's own icons, on the field and on the logo's card alike.
        colors =
            IconButtonDefaults.iconButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
    ) {
        Icon(painterResource(R.drawable.ic_restart_alt), contentDescription = stringResource(label))
    }
}

/**
 * "Your changes were removed", with Undo, for the snackbar's long duration, after Use Radio
 * Browser's details removed [edit]: Undo puts it back.
 */
@Composable
private fun RemovedMessage(edit: StationEdit, model: StationEditViewModel) {
    val snackbars = LocalSnackbarHostState.current
    val message = stringResource(R.string.station_edit_removed)
    val undo = stringResource(R.string.undo)
    LaunchedEffect(edit) {
        val result =
            snackbars.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) model.undo(edit)
        model.removedShown(edit)
    }
}

/** The page's words that name the station's source: Radio Browser, or the Icecast directory. */
private enum class SourceWords(
    @get:StringRes val from: Int,
    @get:StringRes val logoNone: Int,
    @get:StringRes val useName: Int,
    @get:StringRes val useLogo: Int,
    @get:StringRes val useWebsite: Int,
    @get:StringRes val useDetails: Int,
) {
    RadioBrowser(
        R.string.station_edit_from_radio_browser,
        R.string.station_edit_logo_none_radio_browser,
        R.string.station_edit_use_radio_browser_name,
        R.string.station_edit_use_radio_browser_logo,
        R.string.station_edit_use_radio_browser_website,
        R.string.station_edit_use_radio_browser_details,
    ),
    Icecast(
        R.string.station_edit_from_icecast,
        R.string.station_edit_logo_none_icecast,
        R.string.station_edit_use_icecast_name,
        R.string.station_edit_use_icecast_logo,
        R.string.station_edit_use_icecast_website,
        R.string.station_edit_use_icecast_details,
    );

    companion object {
        /** The words for a station from [source]; the page shows no station the user added. */
        fun of(source: StationSource): SourceWords =
            if (source == StationSource.Icecast) Icecast else RadioBrowser
    }
}
