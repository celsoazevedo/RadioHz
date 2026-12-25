package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Help (docs/features/settings-and-menu.md, help): a short built-in help page, in topics. It shows
 * only text from the app, so it has no view model.
 */
@Composable
fun HelpScreen(navigator: Navigator) {
    SubPage(Destination.Help, stringResource(R.string.menu_help), navigator::back) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            // Each topic in a card of its own.
            HELP_TOPICS.forEach { (title, text) -> Group { item { HelpTopic(title, text) } } }
        }
    }
}

/** The help topics, in order: each one's title and text. */
private val HELP_TOPICS: List<Pair<Int, Int>> =
    listOf(
        R.string.help_stations_title to R.string.help_stations,
        R.string.help_favourites_title to R.string.help_favourites,
        R.string.help_now_playing_title to R.string.help_now_playing,
        R.string.help_sleep_timer_title to R.string.help_sleep_timer,
        R.string.help_alarms_title to R.string.help_alarms,
        R.string.help_alarms_missed_title to R.string.help_alarms_missed,
        R.string.help_add_station_title to R.string.help_add_station,
        R.string.help_more_stations_title to R.string.help_more_stations,
        R.string.help_sound_stops_title to R.string.help_sound_stops,
        R.string.help_history_title to R.string.help_history,
        R.string.help_recording_title to R.string.help_recording,
        R.string.help_not_recordable_title to R.string.help_not_recordable,
        R.string.help_backup_title to R.string.help_backup,
        R.string.help_exit_title to R.string.help_exit,
    )

/** One help topic: its [title], in bold and marked as a heading, and its [text]. */
@Composable
private fun HelpTopic(@StringRes title: Int, @StringRes text: Int) {
    Column(
        Modifier.fillMaxWidth()
            .padding(
                start = Dimens.pageMargin,
                end = Dimens.pageMargin,
                top = 14.dp,
                bottom = 14.dp,
            ),
    ) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMediumEmphasized,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
