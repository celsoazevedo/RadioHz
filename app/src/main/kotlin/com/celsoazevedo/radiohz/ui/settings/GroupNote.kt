package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * A note between a page's groups, such as Add a station's suggestion under its group or Recording
 * options' note on converting over its format group: [text] in the page's supporting style, in line
 * with the text inside the groups, as a group's heading is. The text may carry links, as Add a
 * station's does.
 */
@Composable
internal fun GroupNote(text: AnnotatedString) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.padding(
                start = Dimens.pageMargin + LocalWindowLayout.current.groupMargin,
                end = Dimens.pageMargin + LocalWindowLayout.current.groupMargin,
                top = 12.dp,
            ),
    )
}
