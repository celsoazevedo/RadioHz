package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.alarms.AlarmChoice
import com.celsoazevedo.radiohz.ui.components.ChoiceDialog
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.OptionRow
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Settings › Alarm defaults (docs/features/settings-and-menu.md, alarm defaults): how a new alarm
 * rings, one group with the choices of an alarm's card, each showing what is chosen and opening a
 * window of what there is, and Vibrate, a switch. Each applies at once, to the alarms added from
 * then on.
 */
@Composable
fun AlarmDefaultsScreen(model: AlarmDefaultsViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    // The window of choices open, kept through a rotation.
    var choosing by rememberSaveable { mutableStateOf<AlarmChoice?>(null) }
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    SubPage(
        Destination.AlarmDefaults,
        stringResource(R.string.settings_alarm_defaults),
        navigator::back,
    ) { padding ->
        // Nothing shows before the settings are read, so that no row moves as they arrive.
        val chosen = state.choices ?: return@SubPage
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group {
                AlarmChoice.entries.forEach { choice ->
                    item {
                        OptionRow(choice.title, choice.text(resources, chosen), choice.icon) {
                            choosing = choice
                        }
                    }
                }
                item {
                    SwitchRow(
                        label = stringResource(R.string.alarms_vibrate),
                        checked = chosen.vibrate,
                        onCheckedChange = { on -> model.change { it.copy(vibrate = on) } },
                        icon = R.drawable.ic_vibration,
                    )
                }
            }
        }
    }

    val choice = choosing ?: return
    val chosen = state.choices ?: return
    val offered = choice.changes.map { change -> change(chosen) }
    ChoiceDialog(
        title = stringResource(choice.title),
        choices = offered.map { choice.text(resources, it) },
        selected = offered.indexOf(chosen),
        onSelect = {
            choosing = null
            model.change(choice.changes[it])
        },
        onDismiss = { choosing = null },
    )
}
