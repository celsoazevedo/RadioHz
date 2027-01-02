package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.CacheRepository
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.IcecastRepository
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** What the Settings page shows (docs/features/settings-and-menu.md, settings). */
data class SettingsState(
    /** The settings, for the Appearance and Country items; null until read. */
    val settings: Settings? = null,
    /** The country the Stations page uses, for the Country item while it is Automatic. */
    val stationsCountry: Country? = null,
    /** Whether there is a favourite, for the Start page item while it is Automatic. */
    val anyFavourite: Boolean = false,
    /** The space the cache uses, for the Clear cache item; null until read. */
    val cacheBytes: Long? = null,
    /** The backup export or import running now, with how far it has gone: one runs at a time. */
    val transfer: Transfer? = null,
    /** What the player offers for recordings, for the Recording options item; null until read. */
    val recordingOffers: RecordingOffers? = null,
    /** Whether there is a saved recording, for Delete recordings. */
    val anySavedRecording: Boolean = false,
    /** A one-off message for the snackbar; null once it has shown. */
    val message: SettingsMessage? = null,
)

/** A message the Settings page shows once, in the snackbar. */
sealed interface SettingsMessage {
    /** A message with no values. */
    data class Text(@StringRes val text: Int) : SettingsMessage

    /**
     * The cache was cleared: the space it used [before], and what it uses [after]; [icecast], the
     * Icecast directory's list was deleted with it.
     */
    data class CacheCleared(val before: Long, val after: Long, val icecast: Boolean) :
        SettingsMessage

    /** Delete recordings deleted [count] saved recordings. */
    data class RecordingsDeleted(val count: Int) : SettingsMessage
}

/**
 * The logic of the Settings page: the History, Recording, Alarms, Alarms tab and Cast switches,
 * Keep history and Start page, written at once, with what the Automatic start page gives by the
 * [favourites]; what the [player] offers for recordings, which the Recording options item sums up
 * ([readRecordingOffers]); Delete recordings, which deletes every saved recording of [recordings]
 * through the [player], which owns the files and stops one that plays, keeping the recording in
 * progress; clearing the cache, which says when it deleted the [icecast] list; and the backup
 * transfer [backup] runs, which Export backup and Import backup show, each opening its page. The
 * question before deleting recordings is the screen's; this does what was confirmed. Delete history
 * is the shared DeleteHistoryViewModel's.
 */
class SettingsViewModel(
    private val settings: SettingsRepository,
    favourites: FavouriteRepository,
    private val cache: CacheRepository,
    private val icecast: IcecastRepository,
    private val backup: BackupRepository,
    private val recordings: RecordingRepository,
    private val player: RadioPlayer,
) : ViewModel() {
    private val message = MutableStateFlow<SettingsMessage?>(null)

    /** How many times the page has come to the front, each of which reads the storage. */
    private val storageReads = MutableStateFlow(0)

    val state: StateFlow<SettingsState> =
        combine(
                settings.settings,
                // Favourites that cannot be read give Stations, as they do when the app opens.
                combine(
                    settings.stationsCountry,
                    favourites.ids.map { it.isNotEmpty() }.catch { emit(false) },
                    ::Pair,
                ),
                // Space that cannot be read shows none.
                cache.usedBytes.map<Long, Long?> { it }.catch { emit(null) },
                combine(
                    backup.transfer,
                    readRecordingOffers(viewModelScope, settings, player, storageReads),
                    // Recordings that cannot be read give none to delete.
                    recordings.recordings
                        .map { list -> list.any { !it.inProgress } }
                        .distinctUntilChanged()
                        .catch { emit(false) },
                    ::Triple,
                ),
                message,
            ) { settings, (country, anyFavourite), bytes, (running, offers, anySaved), message ->
                SettingsState(
                    settings,
                    country,
                    anyFavourite,
                    bytes,
                    running,
                    offers,
                    anySaved,
                    message,
                )
            }
            .stateForPage(viewModelScope, SettingsState())

    /** Reads again which storage is there for recordings, as the page comes to the front. */
    fun readStorage() = storageReads.update { it + 1 }

    /** The History switch: off, nothing more is saved, and what is saved is kept. */
    fun setHistory(on: Boolean) = change { it.copy(history = on) }

    /** The Recording switch: off, a recording in progress stops (the player sees to it). */
    fun setRecording(on: Boolean) = change { it.copy(recording = on) }

    /** The Alarms switch: off, none rings, and the user's are kept (Alarms sees to it). */
    fun setAlarms(on: Boolean) = change { it.copy(alarms = on) }

    /** The Alarms tab switch: the user's choice, which a first alarm then leaves as it is. */
    fun setAlarmsTab(on: Boolean) = change { it.copy(alarmsTab = on) }

    /** The Cast switch: off, a device cast to is left (the player sees to it). */
    fun setCast(on: Boolean) = change { it.copy(cast = on) }

    fun setStartPage(page: StartPage) = change { it.copy(startPage = page) }

    fun setKeepHistory(keep: KeepFor) = change { it.copy(keepHistory = keep) }

    /**
     * Delete recordings, once confirmed: deletes every saved recording through the player, as a
     * single delete is, keeping the recording in progress; then says how many. A recording on
     * storage that is not there loses its row only, as a single delete does.
     */
    fun deleteRecordings() = write {
        val saved = recordings.recordings.first().filterNot { it.inProgress }
        saved.forEach { player.deleteRecording(it.id) }
        SettingsMessage.RecordingsDeleted(saved.size)
    }

    /**
     * Clears the cache, then says how much space it used before and uses now, and whether it
     * deleted a stored Icecast directory's list, which [icecast] says has been updated.
     */
    fun clearCache() = write {
        val before = cache.usedBytes.first()
        val icecastStored = icecast.status.first().updatedAt != null
        cache.clear()
        SettingsMessage.CacheCleared(before, cache.usedBytes.first(), icecastStored)
    }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /** Writes a change to the settings; a failure says so. */
    private fun change(transform: (Settings) -> Settings) =
        launchWrite(::showText) { settings.update(transform) }

    private fun showText(text: Int) {
        message.value = SettingsMessage.Text(text)
    }

    /** Runs a write and shows the message it returns; a failure says so instead. */
    private fun write(block: suspend () -> SettingsMessage) {
        launchWrite(::showText) { message.value = block() }
    }
}
