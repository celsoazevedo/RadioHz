package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalPagePlace

/**
 * A page opened from another, such as one the app menu opens, one of Settings' pages, a full list
 * or a session's songs: the back button, [title] and the page's [actions] over the [content], which
 * gets the padding that keeps it clear of the header and the system bars, its lower part given to
 * what scrolls in it too ([WithPageEnd]). Tagged with its [destination], as every page is, for the
 * frame's tests. A page still takes taps as it leaves, so the back button acts only while the page
 * is the one the user is on: a second tap would leave the page under it too. While [selection] is
 * given, its bar stands in the header's place.
 */
@Composable
fun SubPage(
    destination: Destination,
    title: String,
    onBack: () -> Unit,
    actions: (@Composable () -> Unit)? = null,
    selection: Selection? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val place = LocalPagePlace.current
    // Transparent, so the frame's background shows.
    Scaffold(
        modifier = Modifier.testTag(destination.toString()),
        containerColor = Color.Transparent,
        topBar = {
            SubPageHeader(
                title,
                { if (place.onTop) onBack() },
                selection = selection,
                actions = actions,
            )
        },
    ) { padding ->
        WithPageEnd(padding) { content(padding) }
    }
}

/**
 * The mark at the end of a row that opens a web page. It reads "Opens in browser", which TalkBack
 * reads after the row's text, so the link says where it goes.
 */
@Composable
fun OpensInBrowser() {
    Icon(
        painterResource(R.drawable.ic_open_in_new),
        contentDescription = stringResource(R.string.settings_opens_in_browser),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        // Where an icon button's icon would be, at a row's end.
        modifier = Modifier.padding(12.dp),
    )
}

/**
 * The one action that completes a page, at its end, the whole width less a group's margins:
 * Material's filled button labelled [label], which calls [onClick], unavailable unless [enabled],
 * as the station form's Save and the backup pages' Export backup and Import are. While the page
 * works, [busy] takes the button's place, showing what it does, as Save's "Trying the address" and
 * a backup's progress do. [colors] are Material's for a filled button unless given, as a
 * recording's details give Delete the error colour and Import backup's Choose a file, with its
 * [icon] before its label and [top] above it, the tonal button's.
 */
@Composable
fun PageButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    @DrawableRes icon: Int? = null,
    top: Dp = 24.dp,
    busy: (@Composable () -> Unit)? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = LocalWindowLayout.current.groupMargin)
                .padding(top = top)
                .heightIn(min = LocalMinimumInteractiveComponentSize.current),
    ) {
        if (busy != null) {
            busy()
        } else {
            Button(
                onClick = onClick,
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.ContentPadding,
                enabled = enabled,
                colors = colors,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (icon != null) {
                    Icon(
                        painterResource(icon),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                }
                Text(label, textAlign = TextAlign.Center)
            }
        }
    }
}
