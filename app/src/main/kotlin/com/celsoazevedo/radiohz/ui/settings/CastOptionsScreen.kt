package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.components.CastThroughPhoneMessage
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.castThroughPhone
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Settings › Cast options (docs/features/settings-and-menu.md, cast options): Play through this
 * device, and while it is on, the audio format and bitrate it sends, each showing its choice and
 * opening a window of its choices; the rows the Cast sheet's options show too. Each applies at
 * once.
 */
@Composable
fun CastOptionsScreen(model: CastOptionsViewModel, navigator: Navigator) {
    val throughPhone by model.throughPhone.on.collectAsStateWithLifecycle()
    val sent by model.throughPhone.sound.collectAsStateWithLifecycle()
    CastThroughPhoneMessage(model.throughPhone)
    SubPage(
        Destination.CastOptions,
        stringResource(R.string.settings_cast_options),
        navigator::back,
    ) { padding ->
        // Nothing shows before the settings are read, so that no row moves as they arrive.
        val on = throughPhone ?: return@SubPage
        val sound = sent ?: return@SubPage
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group { castThroughPhone(model.throughPhone, on, sound, icons = true) }
        }
    }
}
