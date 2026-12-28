package com.celsoazevedo.radiohz.ui.settings

import androidx.lifecycle.ViewModel
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.ui.components.CastThroughPhone

/**
 * The logic of Settings › Cast options (docs/features/settings-and-menu.md, cast options): Play
 * through this device and what it sends, as the Cast sheet has them.
 */
class CastOptionsViewModel(settings: SettingsRepository) : ViewModel() {
    val throughPhone = CastThroughPhone(this, settings)
}
