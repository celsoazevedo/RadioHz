package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.components.AppMenuActions
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.LocalAppMenuActions
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.rememberWebPageOpener
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * The frame's part of adding a station (docs/features/settings-and-menu.md, add a station): the
 * station just saved, whose message the frame shows on whichever page is open, since the form has
 * gone by then. It is kept through a rotation and when Android ends the app in the background.
 */
@Stable
class AddStationFrame
internal constructor(saved: MutableState<String?>, added: MutableState<Boolean>) {
    /** The name of the station just saved, until its message has shown. */
    internal var savedName by saved
        private set

    /** Whether the station just saved was added, rather than changed. */
    internal var savedWasAdded by added
        private set

    /**
     * The form has saved the station named [name]: [added], or changed. The frame says so, and
     * after a station added suggests adding it to Radio Browser.
     */
    fun saved(name: String, added: Boolean) {
        savedWasAdded = added
        savedName = name
    }

    internal fun messageShown() {
        savedName = null
    }
}

/** The frame's [AddStationFrame], kept as the frame's saved state. */
@Composable
fun rememberAddStationFrame(): AddStationFrame {
    val saved = rememberSaveable { mutableStateOf<String?>(null) }
    val added = rememberSaveable { mutableStateOf(false) }
    return remember { AddStationFrame(saved, added) }
}

/**
 * The frame's [AddStationFrame], which the form tells when it has saved; null without the frame.
 */
val LocalAddStation = staticCompositionLocalOf<AddStationFrame?> { null }

/**
 * What the frame shows once the form has saved a station: [frame]'s message in [snackbars], for the
 * snackbar's long duration: after one added, "Harbour Jazz added to favourites. Help others find
 * this station: add it to Radio Browser." with Open Radio Browser, which opens Radio Browser's add
 * page in the browser; after one changed, "Changes saved". The app sends nothing to Radio Browser
 * itself.
 */
@Composable
fun StationSavedMessage(frame: AddStationFrame, snackbars: SnackbarHostState) {
    val name = frame.savedName ?: return
    val message =
        if (frame.savedWasAdded) stringResource(R.string.station_form_added, isolated(name))
        else stringResource(R.string.station_form_changed)
    val action =
        if (frame.savedWasAdded) stringResource(R.string.station_form_open_radio_browser) else null
    val openWebPage by rememberUpdatedState(rememberWebPageOpener())
    LaunchedEffect(frame, name) {
        val result =
            snackbars.showSnackbar(message, actionLabel = action, duration = SnackbarDuration.Long)
        frame.messageShown()
        if (result == SnackbarResult.ActionPerformed) openWebPage(RADIO_BROWSER_ADD_ADDRESS)
    }
}

/**
 * Add a station (docs/features/settings-and-menu.md, add a station), the page the app menu and
 * Settings › Sources open: its two ways to add one, a group of rows, each with its icon in a tonal
 * circle and a line under it, shown whole, that says what it does; then a note that suggests adding
 * a station to Radio Browser, through a link in it ([SuggestionNote]). Search the directory opens
 * Stations with its search bar focused ([AppMenuActions.searchDirectory]), and Enter its address
 * opens the form over this page. It shows only text from the app, so it has no view model.
 */
@Composable
fun AddStationScreen(navigator: Navigator) {
    val menu = LocalAppMenuActions.current
    val open = stringResource(R.string.settings_open)
    SubPage(
        Destination.AddStation,
        stringResource(R.string.menu_add_station),
        navigator::back,
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group {
                item {
                    ListRow(
                        headline = stringResource(R.string.add_station_search),
                        supporting = stringResource(R.string.add_station_search_detail),
                        leading = { TonalIcon(R.drawable.ic_search) },
                        onClick = menu.searchDirectory,
                        onClickLabel = open,
                    )
                }
                item {
                    ListRow(
                        headline = stringResource(R.string.add_station_enter),
                        supporting = stringResource(R.string.add_station_enter_detail),
                        leading = { TonalIcon(R.drawable.ic_link) },
                        onClick = { navigator.navigate(Destination.StationForm()) },
                        onClickLabel = open,
                    )
                }
            }
            SuggestionNote()
        }
    }
}

/**
 * The note under Add a station's choices, a [GroupNote]: "Stations you add are saved only on this
 * device. To help others find them, add them to Radio Browser." Its last words are a link, in the
 * accent colour and underlined, that opens Radio Browser's page for adding a station through
 * [rememberWebPageOpener]; focused or hovered, it takes the highlight's colours, since a link draws
 * no indication of its own. The link's words go into the sentence through its placeholder, so that
 * a translation puts them where its grammar needs. Accessibility services get the link as a
 * clickable span of the note's text, as Compose gives every link in a text, and TalkBack offers it
 * from the note; it takes the keyboard's focus. A touch reaches it within 48 dp around its line:
 * Compose keeps a link's minimum touch target (TextLinkScope, Compose Foundation 1.13, unless
 * `isLinkMinimumTouchTargetSizeZeroEnabled`, off by default), and nothing else that can be tapped
 * is near.
 */
@Composable
private fun SuggestionNote() {
    val openWebPage = rememberWebPageOpener()
    val link = stringResource(R.string.add_station_suggestion_link)
    val sentence = stringResource(R.string.add_station_suggestion, link)
    val colours = MaterialTheme.colorScheme
    val highlight =
        SpanStyle(color = colours.onSecondaryContainer, background = colours.secondaryContainer)
    val text =
        remember(sentence, link, colours, openWebPage) {
            buildAnnotatedString {
                append(sentence)
                val start = sentence.indexOf(link)
                if (start >= 0) {
                    addLink(
                        LinkAnnotation.Clickable(
                            tag = RADIO_BROWSER_ADD_ADDRESS,
                            styles =
                                TextLinkStyles(
                                    style =
                                        SpanStyle(
                                            color = colours.primary,
                                            textDecoration = TextDecoration.Underline,
                                        ),
                                    focusedStyle = highlight,
                                    hoveredStyle = highlight,
                                ),
                        ) {
                            openWebPage(RADIO_BROWSER_ADD_ADDRESS)
                        },
                        start,
                        start + link.length,
                    )
                }
            }
        }
    GroupNote(text)
}
