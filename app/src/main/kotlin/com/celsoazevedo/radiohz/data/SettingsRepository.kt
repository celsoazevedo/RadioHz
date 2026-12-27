package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Settings
import kotlinx.coroutines.flow.Flow

/** The settings and remembered choices of docs/settings.md, kept with DataStore. */
interface SettingsRepository {
    /** Every setting, as the phone can apply it. */
    val settings: Flow<Settings>

    /** Changes settings at once, in one write: `update { it.copy(theme = Theme.Green) }`. */
    suspend fun update(transform: (Settings) -> Settings)

    /**
     * The country the Stations page uses: the chosen one, or for Automatic the SIM's or network's
     * country, then the phone's region; null if none of them gives a country.
     */
    val stationsCountry: Flow<Country?>

    /**
     * The country Automatic gives, whatever the choice: the SIM's or network's country, then the
     * phone's region; null if none of them gives a country. Settings › Country shows it on the
     * Automatic row while another country is chosen.
     */
    val automaticCountry: Flow<Country?>

    /**
     * The player's messages not yet shown, by their storage keys (docs/settings.md, kept for the
     * player). Only the player reads and writes them; they are not in the backup.
     */
    val pendingMessages: Flow<Set<String>>

    /** Changes the pending messages in one write. */
    suspend fun updatePendingMessages(transform: (Set<String>) -> Set<String>)

    /**
     * Whether the debug log is on (docs/settings.md, the debug log): off until switched on. This
     * device's own choice, so it is not in the backup.
     */
    val debugLog: Flow<Boolean>

    /** Switches the debug log on or off. */
    suspend fun setDebugLog(on: Boolean)
}
