package com.celsoazevedo.radiohz.ui.settings

import androidx.lifecycle.ViewModel
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.components.CastThroughPhone

/** The logic of Settings › Cast: its one setting, which the Cast sheet shows too. */
class CastViewModel(settings: SettingsRepository, player: RadioPlayer) : ViewModel() {
    val throughPhone = CastThroughPhone(this, settings, player)
}
