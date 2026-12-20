package com.celsoazevedo.radiohz.ui.player

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.ui.components.CopyButton
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.GroupScope
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.OpensInBrowser
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.rememberWebPageOpener
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.bitrateLabel
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.editStationPage
import com.celsoazevedo.radiohz.ui.settings.radioBrowserStationAddress
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.text.NumberFormat
import java.util.Locale

/**
 * A station's details (docs/features/player.md, station details), the page the player's menu opens
 * for a live station: headed by its name as shown, with the user's edit, and Edit station, which
 * opens the page that edits it with [navigator]; first View on Radio Browser for one of
 * radio-browser's stations, then what the app knows of it in three groups, the station, its stream
 * and, for such a station, the directory's, each field a row with its name, its value and a button
 * that copies the value. A field with no value is left out. The stored fields show at once; those
 * only radio-browser's record has come in their rows as it arrives, and stay out when it does not.
 */
@Composable
fun StationDetailsScreen(
    key: Destination.StationDetails,
    model: StationDetailsViewModel,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val edited = state.station
    val station = edited?.shown
    SubPage(
        key,
        station?.name?.takeIf { it.isNotEmpty() }
            ?: stringResource(R.string.player_station_details),
        navigator::back,
        // Once the station is read, which says which page edits it.
        actions =
            station?.let {
                { EditStationButton { navigator.navigate(editStationPage(it)) } }
            },
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            if (edited != null) Fields(edited, state.details)
        }
    }
}

/** The header's Edit station, an icon button, which calls [onClick]. */
@Composable
private fun EditStationButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
        Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.edit_station))
    }
}

/**
 * The groups of fields of the [edited] station as shown, with the [details] of radio-browser's
 * record when known. A field the user edited (the name, the logo and the website) says so, with its
 * source's value under it.
 */
@Composable
private fun Fields(edited: EditedStation, details: RadioBrowserDetails?) {
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val times = rememberTimeFormats()
    val station = edited.shown
    val original = edited.original
    val fromRadioBrowser = station.source == StationSource.RadioBrowser
    val ownLogo = stringResource(R.string.station_form_logo_image)
    // An image from the device is named so, never by its internal name.
    val logo = { favicon: String -> if (isOwnLogo(favicon)) ownLogo else favicon }
    // The line under a field the user edited, with its [sourceValue] as the source has it; null
    // for a field as the source has it.
    fun edit(shown: String, sourceValue: String, shownSource: String = sourceValue) =
        if (shown == sourceValue) {
            null
        } else {
            sourcesValue(resources, station.source, shownSource, locale)
        }
    if (fromRadioBrowser) ViewOnRadioBrowser(station.id)
    Group(heading = stringResource(R.string.station_details_station)) {
        field(R.string.station_details_name, station.name, edit(station.name, original.name))
        field(
            R.string.station_details_logo,
            logo(station.favicon),
            edit(station.favicon, original.favicon, logo(original.favicon)),
        )
        field(
            R.string.station_details_website,
            station.homepage,
            edit(station.homepage, original.homepage),
        )
        field(R.string.station_details_tags, listed(station.tags))
        field(
            R.string.station_details_country,
            countryName(Country(station.countryCode), locale).ifEmpty { station.countryCode },
        )
        field(R.string.station_details_region, station.state)
        if (fromRadioBrowser) {
            arriving(R.string.station_details_languages, details?.languages?.let(::listed))
        }
    }
    Group(heading = stringResource(R.string.station_details_stream)) {
        field(R.string.station_details_stream_address, station.url)
        field(R.string.station_details_resolved_address, station.urlResolved)
        field(R.string.station_details_format, station.codec)
        field(R.string.station_details_bitrate, bitrateLabel(resources, station.bitrate).orEmpty())
        field(R.string.station_details_hls, yesOrNo(resources, station.hls))
    }
    if (fromRadioBrowser) {
        Group(heading = stringResource(R.string.station_details_radio_browser)) {
            field(R.string.station_details_id, station.id)
            directoryFields(details, resources, locale, times)
        }
    }
}

/**
 * View on Radio Browser, in a group of its own, which opens the page there of the station with
 * [stationId], as the player's menu does.
 */
@Composable
private fun ViewOnRadioBrowser(stationId: String) {
    val openPage = rememberWebPageOpener()
    val open = stringResource(R.string.settings_open)
    Group {
        item {
            ListRow(
                headline = stringResource(R.string.player_view_on_radio_browser),
                leading = { TonalIcon(R.drawable.ic_public) },
                trailing = { OpensInBrowser() },
                onClick = { openPage(radioBrowserStationAddress(stationId)) },
                onClickLabel = open,
            )
        }
    }
}

/**
 * The fields only radio-browser's record has, each coming in its row once [details] arrive with it.
 */
private fun GroupScope.directoryFields(
    details: RadioBrowserDetails?,
    resources: Resources,
    locale: Locale,
    times: TimeFormats,
) {
    val count = NumberFormat.getIntegerInstance(locale)
    val degrees = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 6 }
    arriving(R.string.station_details_votes, details?.votes?.let(count::format))
    arriving(R.string.station_details_clicks, details?.clicks?.let(count::format))
    arriving(R.string.station_details_last_check, details?.lastCheck?.let(times::dayAndTime))
    arriving(
        R.string.station_details_last_check_passed,
        details?.lastCheckPassed?.let { yesOrNo(resources, it) },
    )
    arriving(
        R.string.station_details_last_passed_check,
        details?.lastPassedCheck?.let(times::dayAndTime),
    )
    arriving(R.string.station_details_last_change, details?.lastChange?.let(times::dayAndTime))
    arriving(R.string.station_details_latitude, details?.latitude?.let(degrees::format))
    arriving(R.string.station_details_longitude, details?.longitude?.let(degrees::format))
}

/**
 * The row of the field named [label] with its [value], unless the value is empty; with [edited],
 * the line of its source's value under a field the user edited, also when the user's value is none.
 */
private fun GroupScope.field(@StringRes label: Int, value: String, edited: String? = null) {
    if (value.isNotEmpty() || edited != null) item { FieldRow(label, value, edited) }
}

/**
 * The line under a field the user edited: its [value] as the station's [source], radio-browser or
 * the Icecast directory, has it ("Radio Browser: Harbour Jazz"), or that it has none. A station the
 * user added has no edits.
 */
private fun sourcesValue(
    resources: Resources,
    source: StationSource,
    value: String,
    locale: Locale,
): String {
    val icecast = source == StationSource.Icecast
    return if (value.isEmpty()) {
        resources.getString(
            if (icecast) R.string.edited_icecast_none else R.string.edited_radio_browser_none,
        )
    } else {
        resources.getString(
            if (icecast) R.string.edited_icecast_value else R.string.edited_radio_browser_value,
            isolated(value, locale),
        )
    }
}

/**
 * The row of a field of radio-browser's record, named [label], which opens its room as its [value]
 * arrives and stays out while the value is null or empty.
 */
private fun GroupScope.arriving(@StringRes label: Int, value: String?) {
    item(visible = !value.isNullOrEmpty()) { FieldRow(label, value.orEmpty()) }
}

/**
 * A field: its name, [label], over its [value], shown whole, and at its end the copy button, which
 * puts the value on the clipboard. An address is text here, not a link: copying is its one action.
 * A field the user edited is named so ("Name · Edited"), with [edited], its source's value, in a
 * smaller line under its value; with no value, as a website the user removed, it has that line
 * alone and nothing to copy.
 */
@Composable
private fun FieldRow(@StringRes label: Int, value: String, edited: String? = null) {
    val name = stringResource(label)
    ListRow(
        headline =
            if (edited == null) name else stringResource(R.string.station_details_edited, name),
        supporting = value.ifEmpty { null },
        trailing =
            if (value.isEmpty()) {
                null
            } else {
                { CopyButton(value, stringResource(R.string.station_details_copy, name)) }
            },
        below =
            edited?.let {
                {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
    )
}

/**
 * [tags], or radio-browser's languages, comma-separated as radio-browser sends them, with one space
 * after each comma and none left empty: "jazz, swing".
 */
private fun listed(tags: String): String =
    tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

private fun yesOrNo(resources: Resources, yes: Boolean): String =
    resources.getString(if (yes) R.string.station_details_yes else R.string.station_details_no)
