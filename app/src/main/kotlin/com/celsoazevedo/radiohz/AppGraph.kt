package com.celsoazevedo.radiohz

import android.content.Context
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.CacheRepository
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.DatabaseReset
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.IcecastRepository
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.ReferenceRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.image.LogoRepository
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.PlaybackGraph
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.StreamCheck
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.placeAndTags
import com.celsoazevedo.radiohz.ui.format.stationDetails

/**
 * Everything the screens use: the repositories and the player, each as narrow as screens need. The
 * recorder's writes to the recordings index and the logo store's clearing are not here: screens
 * read recordings, and clear the cache through [cache] alone. The app has one, [RadioHzGraph], made
 * by the Application; UI tests pass one built from fakes.
 */
interface AppGraph {
    val stations: StationRepository

    /** The stations the user adds. */
    val ownStations: OwnStationRepository

    /** The user's edits of stations from radio-browser and the Icecast directory. */
    val stationEdits: StationEditRepository
    val references: ReferenceRepository
    val favourites: FavouriteRepository
    val history: HistoryRepository
    val recordings: RecordingRepository
    val settings: SettingsRepository

    /** The user's alarms. */
    val alarms: AlarmRepository
    val backup: BackupRepository

    /** The Icecast directory's list, an optional source of search results. */
    val icecast: IcecastRepository
    val cache: CacheRepository
    val logos: LogoRepository
    val player: RadioPlayer

    /** The ringing alarm, and what stands in the way of alarms. */
    val alarmControls: AlarmControls

    /** Tries a stream address before a station the user adds is saved. */
    val streamCheck: StreamCheck

    /** Whether the database was reset, which the frame tells the user once. */
    val databaseReset: DatabaseReset
}

/**
 * The app's graph, made of the data graph and the playback graph, each filled in by its own code.
 * Members are read when used, so the app starts even while a part is not built yet. The playback
 * service reaches [playback] through the Application.
 *
 * @constructor For the emulator tests only, which pass a data graph built against local servers
 *   (docs/testing.md, whole-app emulator tests). The app builds the graph from a [Context].
 */
class RadioHzGraph internal constructor(context: Context, private val data: DataGraph) : AppGraph {
    /** The app's graph, over the real database, DNS and network. */
    constructor(context: Context) : this(context, DataGraph(context))

    val playback =
        PlaybackGraph(
            context,
            data,
            (context.applicationContext as RadioHzApplication).alarms,
            (context.applicationContext as RadioHzApplication).languages,
            playingOn = { device ->
                val locale = context.resources.configuration.locales[0]
                context.getString(R.string.cast_playing_on, isolated(device, locale))
            },
            stationDetails = { station, stream ->
                stationDetails(context.resources, station, stream)
            },
            castDetails = { station ->
                placeAndTags(station, context.resources.configuration.locales[0]).ifEmpty { null }
            },
        )

    override val stations
        get() = data.stations

    override val ownStations
        get() = data.ownStations

    override val stationEdits
        get() = data.stationEdits

    override val references
        get() = data.references

    override val favourites
        get() = data.favourites

    override val history
        get() = data.history

    override val recordings: RecordingRepository
        get() = data.recordings

    override val settings
        get() = data.settings

    override val alarms: AlarmRepository
        get() = data.alarms

    override val backup
        get() = data.backup

    override val icecast
        get() = data.icecast

    override val cache
        get() = data.cache

    override val logos: LogoRepository
        get() = data.logos

    override val databaseReset
        get() = data.databaseReset

    override val player
        get() = playback.player

    override val alarmControls: AlarmControls
        get() = playback.alarmControls

    override val streamCheck
        get() = playback.streamCheck

    /**
     * Called by the app's screen each time it is created; starts the network start-up work once per
     * process (docs/architecture.md, start-up work).
     */
    fun onAppOpened() {
        data.onAppOpened()
    }

    /** Called by the app's screen each time it comes to the front; sends the play reports due. */
    fun onAppShown() {
        data.onAppShown()
    }

    /**
     * Stops the background work of every part of the graph and returns once what can be waited for
     * has ended; the graph is unusable after. For tests only, which end the app's graph before the
     * next test (GraphSeamRuleTest): the app's graph lives as long as its process. Playback stops
     * first, since it writes through the data graph.
     */
    internal suspend fun stopBackgroundWork() {
        playback.stopBackgroundWork()
        data.stopBackgroundWork()
    }

    /**
     * Returns once the start-up work that building the graph starts has ended: the data graph's
     * ([DataGraph.awaitStartUpWork]) and the recovery of recordings. For tests only, which store
     * rows themselves: the start-up pruning would otherwise delete a station that nothing yet
     * refers to (docs/testing.md, the seam and its guard).
     */
    internal suspend fun awaitStartUpWork() {
        data.awaitStartUpWork()
        playback.awaitStartUpWork()
    }
}
