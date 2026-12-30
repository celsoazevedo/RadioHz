package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.focusFromKeyboard

/**
 * About › A licence's text (docs/features/settings-and-menu.md, about): the full text the app
 * carries for [licence], an SPDX identifier, which is the title. Each paragraph is an item of its
 * own, so a long text is laid out only as far as it shows, and a screen reader reads it a paragraph
 * at a time.
 */
@Composable
fun LicenceTextScreen(licence: String, model: ReadingViewModel<String>, navigator: Navigator) {
    val paragraphs by model.list.collectAsStateWithLifecycle()
    val error = stringResource(R.string.licence_text_error)
    SubPage(Destination.LicenceText(licence), licence, navigator::back) { padding ->
        SettingsListContent(
            state = paragraphs,
            // An empty text is as unreadable as a missing one.
            emptyText = error,
            errorText = error,
            onRetry = model::retry,
            padding = padding,
        ) { items ->
            items(items) { paragraph -> Paragraph(paragraph) }
        }
    }
}

/**
 * One paragraph of a licence's text. Licence texts are English, so it is left to right in every
 * layout, even when it has no letter to take its direction from. It takes focus, shown as a row
 * shows it, so that a keyboard moves through the text a paragraph at a time and Page Up and Page
 * Down scroll it: Compose's lists scroll by key only from an item that has focus.
 */
@Composable
private fun Paragraph(text: String) {
    val interactions = remember { MutableInteractionSource() }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
        modifier =
            Modifier.fillMaxWidth()
                .focusFromKeyboard()
                .focusable(interactionSource = interactions)
                .indication(interactions, LocalIndication.current)
                .padding(horizontal = Dimens.pageMargin, vertical = 6.dp),
    )
}
