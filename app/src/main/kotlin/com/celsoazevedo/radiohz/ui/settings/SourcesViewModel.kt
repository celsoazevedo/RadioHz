package com.celsoazevedo.radiohz.ui.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.IcecastRepository
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.components.asListState
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** What Settings › Sources shows (docs/features/settings-and-menu.md, sources). */
data class SourcesState(
    /** The stations the user added, by name. */
    val stations: ListState<List<Station>> = ListState.Loading,
    /** Whether radio-browser is told which of its stations were played. */
    val playReports: Boolean = true,
    /** The Icecast directory's settings; null until the settings are read. */
    val icecast: IcecastChoice? = null,
    /**
     * When the Icecast directory's list was last updated, and whether an update runs: one the app
     * started, or the user's from the moment Update is tapped.
     */
    val icecastStatus: IcecastStatus = IcecastStatus(),
    /**
     * Whether a list was stored since the page opened, by the user's Update or the app's own, and
     * no update runs: Update has gone until the page opens again.
     */
    val icecastUpdated: Boolean = false,
    /** A one-off message for the snackbar; null once it has shown. */
    val message: SourcesMessage? = null,
    /**
     * The alarms of the stations the user added, by station ID: they go with their station, so the
     * question before it is deleted names them.
     */
    val alarms: Map<String, List<Alarm>> = emptyMap(),
)

/** The settings of the Icecast directory. */
data class IcecastChoice(val on: Boolean, val update: IcecastUpdate, val wifiOnly: Boolean)

/** A message Settings › Sources shows once, in the snackbar. */
sealed interface SourcesMessage {
    /**
     * A message with no values: a failed write, a station that the player has loaded, or how an
     * update the user asked for ended.
     */
    data class Text(val text: Int) : SourcesMessage

    /** The station named [name] was deleted. */
    data class Deleted(val name: String) : SourcesMessage
}

/**
 * The logic of Settings › Sources: the play reports' switch; the Icecast directory's switch and its
 * settings, each written at once, and updating its list, which, once stored, takes Update away for
 * as long as the page is open, so that the directory is not asked again and again; the stations the
 * user added, and deleting one, which the screen asks about first. A station the player has loaded
 * is not deleted, and the page says why. The page is open while it is on the back stack: a
 * rotation, a page opened over it and Android ending the app in the background keep it so, as
 * [savedState] keeps the list's time as the page opened.
 */
class SourcesViewModel(
    private val ownStations: OwnStationRepository,
    private val settings: SettingsRepository,
    private val icecast: IcecastRepository,
    alarms: AlarmRepository,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val retries = MutableStateFlow(0)
    private val message = MutableStateFlow<SourcesMessage?>(null)

    /** Whether the user's update runs, from the tap, before the repository says so. */
    private val updating = MutableStateFlow(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<SourcesState> =
        combine(
                retries.flatMapLatest { ownStations.stations.asListState() },
                settings.settings
                    .map {
                        it.playReports to
                            IcecastChoice(it.icecastDirectory, it.icecastUpdate, it.icecastWifiOnly)
                    }
                    .distinctUntilChanged(),
                combine(icecast.status, updating) { status, updating ->
                    if (updating) status.copy(updating = true) else status
                },
                message,
                // Alarms that cannot be read are not named, and the station can still be deleted.
                alarms.alarms
                    .map { all -> all.groupBy({ it.station.id }, { it.alarm }) }
                    .catch { emit(emptyMap()) },
            ) { stations, (playReports, icecast), status, message, alarms ->
                SourcesState(
                    stations,
                    playReports,
                    icecast,
                    status,
                    updatedSinceOpened(status),
                    message,
                    alarms,
                )
            }
            .stateForPage(viewModelScope, SourcesState())

    /** Reads the stations again after a failed read. */
    fun retry() {
        retries.value++
    }

    fun setPlayReports(on: Boolean) = write { it.copy(playReports = on) }

    fun setIcecast(on: Boolean) = write { it.copy(icecastDirectory = on) }

    fun setIcecastUpdate(update: IcecastUpdate) = write { it.copy(icecastUpdate = update) }

    fun setIcecastWifiOnly(on: Boolean) = write { it.copy(icecastWifiOnly = on) }

    /**
     * Downloads the Icecast directory's list now, and says how that ended. A tap while the user's
     * update runs does nothing, so it ends with one message.
     */
    fun updateIcecast() {
        if (!updating.compareAndSet(expect = false, update = true)) return
        launchWrite({ message.value = SourcesMessage.Text(it) }) {
            try {
                val updated = icecast.updateNow()
                message.value =
                    SourcesMessage.Text(
                        if (updated) R.string.sources_icecast_updated
                        else R.string.sources_icecast_update_failed,
                    )
            } finally {
                updating.value = false
            }
        }
    }

    /** Deletes [station], which the user confirmed. */
    fun delete(station: Station) =
        launchWrite({ message.value = SourcesMessage.Text(it) }) {
            message.value =
                if (ownStations.delete(station.id)) SourcesMessage.Deleted(station.name)
                else SourcesMessage.Text(R.string.sources_in_player)
        }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /**
     * Whether a list was stored since the page opened, by its time ([status]) against the time the
     * list had then, the first read, and no update runs. A list deleted, as the switch goes off,
     * has none, so an update that then fails leaves Update to try again.
     */
    private fun updatedSinceOpened(status: IcecastStatus): Boolean {
        if (OPENED_WITH !in savedState) savedState[OPENED_WITH] = status.updatedAt
        val updatedAt = status.updatedAt ?: return false
        return !status.updating && updatedAt != savedState.get<Instant>(OPENED_WITH)
    }

    /** Writes a change to the settings; a failure says so in the snackbar. */
    private fun write(transform: (Settings) -> Settings) =
        launchWrite({ message.value = SourcesMessage.Text(it) }) { settings.update(transform) }

    private companion object {
        /** The key of the time the list had as the page opened, null when it had none. */
        const val OPENED_WITH = "sources_icecast_opened_with"
    }
}
