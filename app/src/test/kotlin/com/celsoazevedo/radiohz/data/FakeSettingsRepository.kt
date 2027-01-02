package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/**
 * The settings, in memory, starting at their defaults. A test sets [settings] directly to start a
 * screen in a given state, and [automaticCountry] for the country Automatic finds. A test holds
 * back the changes with [hold].
 */
class FakeSettingsRepository : SettingsRepository {
    override val settings = MutableStateFlow(Settings())

    /** The SIM's, network's or phone's country that Automatic gives; null when none gives one. */
    override val automaticCountry = MutableStateFlow<Country?>(Country("GB"))

    override val pendingMessages = MutableStateFlow<Set<String>>(emptySet())

    /** While set and not complete, [update] waits for it, as for a slow device. */
    var hold: CompletableDeferred<Unit>? = null

    override suspend fun update(transform: (Settings) -> Settings) {
        hold?.await()
        settings.update(transform)
    }

    override val stationsCountry: Flow<Country?> =
        combine(settings, automaticCountry) { settings, automatic ->
            when (val choice = settings.country) {
                CountryChoice.Automatic -> automatic
                is CountryChoice.Chosen -> choice.country
            }
        }

    override suspend fun updatePendingMessages(transform: (Set<String>) -> Set<String>) {
        pendingMessages.update(transform)
    }

    override val debugLog = MutableStateFlow(false)

    override suspend fun setDebugLog(on: Boolean) {
        debugLog.value = on
    }
}
