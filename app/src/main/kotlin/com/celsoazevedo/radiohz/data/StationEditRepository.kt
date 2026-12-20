package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.StationEdit
import kotlinx.coroutines.flow.Flow

/**
 * The user's edits of stations from radio-browser and the Icecast directory: their own name, logo
 * and website, kept on this device only (docs/data.md, station edits). Every read of a station in
 * the data layer applies them, so screens, the player and the media session show them without
 * asking here; only the edit page and Station details, which show the source's values too, read
 * [station]. A station the user added has no edits: its own form changes it.
 */
interface StationEditRepository {
    /**
     * The stored station with [stationId] as its source has it, with the user's edit, at once and
     * each time either changes; null when the phone does not have it.
     */
    fun station(stationId: String): Flow<EditedStation?>

    /**
     * Saves the user's [name], [logo] and [website] for the station with [stationId]. The name is
     * cleaned and capped as any station's; the addresses are kept in their canonical form, a logo
     * also as what [OwnStationRepository.keepLogo] returned. A field that is the source's value,
     * and a name that is empty once cleaned, is kept as the source has it; with all three so, the
     * station has no edit. An empty website is none. Does nothing for a station the user added or
     * one the phone does not have.
     */
    suspend fun save(stationId: String, name: String, logo: String, website: String)

    /**
     * Removes every edit of the station with [stationId] and returns it, for Undo; null if none.
     */
    suspend fun reset(stationId: String): StationEdit?

    /**
     * Puts back [edit], which [reset] removed (Undo). Does nothing if its station is not stored.
     */
    suspend fun restore(edit: StationEdit)
}
