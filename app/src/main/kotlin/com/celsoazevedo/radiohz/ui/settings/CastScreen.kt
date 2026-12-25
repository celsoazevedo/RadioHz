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
import com.celsoazevedo.radiohz.ui.components.CastThroughPhoneRow
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Settings › Cast (docs/features/settings-and-menu.md, cast): Play through this device, a switch
 * that applies at once, while casting too; then, under DLNA, that its connections are not
 * encrypted, which cannot be changed. A way of casting has a group of its own only for what is true
 * of it alone.
 */
@Composable
fun CastScreen(model: CastViewModel, navigator: Navigator) {
    val throughPhone by model.throughPhone.on.collectAsStateWithLifecycle()
    CastThroughPhoneMessage(model.throughPhone)
    SubPage(Destination.Cast, stringResource(R.string.cast_title), navigator::back) { padding ->
        // Nothing shows before the settings are read, so that no switch moves as they arrive.
        val on = throughPhone ?: return@SubPage
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group {
                item {
                    CastThroughPhoneRow(
                        model.throughPhone,
                        on,
                        R.string.cast_through_phone_explained,
                    )
                }
            }
            Group(heading = stringResource(R.string.cast_kind_dlna)) {
                item {
                    ListRow(
                        headline = stringResource(R.string.cast_dlna_not_encrypted),
                        supporting = stringResource(R.string.cast_dlna_not_encrypted_detail),
                    )
                }
            }
        }
    }
}
