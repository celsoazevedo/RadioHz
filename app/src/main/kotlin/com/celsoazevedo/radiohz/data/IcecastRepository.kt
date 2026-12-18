package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.IcecastStatus
import kotlinx.coroutines.flow.Flow

/**
 * The Icecast directory's list, an optional source of search results (docs/data.md, the Icecast
 * directory), kept as the settings ask: downloaded while the app is on screen, at most once in the
 * chosen interval, only on Wi-Fi when that is set, and deleted when the switch is off.
 */
interface IcecastRepository {
    /**
     * When the list was last updated, and whether an update runs, at once and on each change; not
     * updated when the database cannot say, and the flow ends there.
     */
    val status: Flow<IcecastStatus>

    /**
     * Keeps the list as the settings ask until cancelled. The app calls it while its window is on
     * screen, never otherwise: with the switch on, the list is downloaded when it is missing or
     * older than the chosen interval, the phone is online and, when Only on Wi-Fi is on, on a
     * network that is not metered; with the switch off, the list is deleted. An update that has
     * started finishes even if this is cancelled. A try the database fails ends alone, and this
     * goes on.
     */
    suspend fun keepUpdated()

    /**
     * Downloads the list now, on any network, as the user's Update in Settings, at most once every
     * 30 seconds. Returns whether it was stored. Does nothing and returns false while the switch is
     * off. The update finishes even if the caller is cancelled.
     */
    suspend fun updateNow(): Boolean
}
