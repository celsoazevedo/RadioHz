package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.ReferenceRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What Settings › Country shows (docs/features/settings-and-menu.md, country). */
data class CountryState(
    /** The choice in the settings; null until they are read. */
    val choice: CountryChoice? = null,
    /** The country Automatic gives, whatever the choice; null when none is found. */
    val automatic: Country? = null,
    /** Every country the phone knows, not yet named or sorted: the screen does that. */
    val countries: List<Country> = emptyList(),
    /** A one-off message, such as a failed write, for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/**
 * The logic of Settings › Country: the choice, Automatic or a country, and the phone's countries.
 * The list comes from the phone, so it has no loading or network states.
 */
class CountryViewModel(
    private val settings: SettingsRepository,
    references: ReferenceRepository,
) : ViewModel() {
    private val countries = references.countries()

    private val message = MutableStateFlow<Int?>(null)

    val state: StateFlow<CountryState> =
        combine(
                settings.settings.map { it.country }.distinctUntilChanged(),
                settings.automaticCountry,
                message,
            ) { choice, automatic, message ->
                CountryState(
                    choice = choice,
                    automatic = automatic,
                    countries = countries,
                    message = message,
                )
            }
            .stateForPage(viewModelScope, CountryState())

    /** Makes [choice] the country of the Stations page, at once. */
    fun choose(choice: CountryChoice) =
        launchWrite({ message.value = it }) { settings.update { it.copy(country = choice) } }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }
}
