package com.celsoazevedo.radiohz.testing

import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.data.FakeAlarmRepository
import com.celsoazevedo.radiohz.data.FakeBackupRepository
import com.celsoazevedo.radiohz.data.FakeCacheRepository
import com.celsoazevedo.radiohz.data.FakeDatabaseReset
import com.celsoazevedo.radiohz.data.FakeFavouriteRepository
import com.celsoazevedo.radiohz.data.FakeHistoryRepository
import com.celsoazevedo.radiohz.data.FakeIcecastRepository
import com.celsoazevedo.radiohz.data.FakeOwnStationRepository
import com.celsoazevedo.radiohz.data.FakeRecordingIndex
import com.celsoazevedo.radiohz.data.FakeReferenceRepository
import com.celsoazevedo.radiohz.data.FakeSettingsRepository
import com.celsoazevedo.radiohz.data.FakeStationEditRepository
import com.celsoazevedo.radiohz.data.FakeStationRepository
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.image.LogoRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.playback.FakeAlarmControls
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.StreamCheck
import kotlinx.coroutines.flow.update

/**
 * A whole working app graph for UI tests, made of the fakes and wired as the real one is: they
 * share one set of stored stations, History sets favourites' last-played times, deleting a
 * recording through the player removes its row, and Clear cache spares what the other fakes refer
 * to. It starts empty: every list is Loading until the test sets it, and nothing is playing.
 *
 * Each fake is a member under its own type, so a test drives it directly, for example
 * `graph.stations.setList(...)` or `graph.player.state.value = ...`. The code under test sees only
 * [AppGraph]: recordings read-only, logos without clearing. Each fake can also be given, to share
 * one between graphs or to start it filled.
 */
class TestAppGraph(
    override val stations: FakeStationRepository = FakeStationRepository(),
    override val references: FakeReferenceRepository = FakeReferenceRepository(),
    override val settings: FakeSettingsRepository = FakeSettingsRepository(),
    override val favourites: FakeFavouriteRepository = FakeFavouriteRepository(stations),
    override val history: FakeHistoryRepository = FakeHistoryRepository(stations, favourites),
    /** The whole index; the code under test gets it as the read-only [RecordingRepository]. */
    val recordingIndex: FakeRecordingIndex = FakeRecordingIndex(stations),
    /** The whole logo store; the code under test gets it as a [LogoRepository]. */
    val logoStore: FakeLogoStore = FakeLogoStore(),
    override val player: FakeRadioPlayer = FakeRadioPlayer(recordingIndex),
    override val backup: FakeBackupRepository = FakeBackupRepository(settings, favourites),
    override val databaseReset: FakeDatabaseReset = FakeDatabaseReset(),
    override val ownStations: FakeOwnStationRepository =
        FakeOwnStationRepository(stations, favourites),
    override val icecast: FakeIcecastRepository = FakeIcecastRepository(settings),
    override val stationEdits: FakeStationEditRepository = FakeStationEditRepository(stations),
    override val alarms: FakeAlarmRepository = FakeAlarmRepository(stations),
    override val alarmControls: FakeAlarmControls = FakeAlarmControls(),
    /** Whether each stream address plays, as the check before saving a station finds it. */
    val playable: MutableMap<String, Boolean> = mutableMapOf(),
) : AppGraph {
    /** Every address the check tried, in order. */
    val checkedStreams = mutableListOf<String>()

    override val streamCheck = StreamCheck { address ->
        checkedStreams += address
        playable[address] ?: true
    }

    override val recordings: RecordingRepository = recordingIndex

    override val logos: LogoRepository = logoStore

    override val cache =
        FakeCacheRepository(stations, logoStore, icecast) {
            favourites.current.map { it.station.id }.toSet() +
                history.stationIds +
                recordingIndex.current.map { it.station.id } +
                listOfNotNull((player.state.value.item as? PlayerItem.LiveStation)?.station?.id)
        }

    /**
     * Fills the graph with [SampleData]: its stations stored, with Popular worldwide showing them
     * all, its favourites, sessions with their songs, and recordings. Nothing is playing; set
     * [player]'s state to one of [SampleData]'s player states for that.
     */
    fun withSampleData(): TestAppGraph = apply {
        stations.put(*SampleData.stations.toTypedArray())
        stations.setList(
            ListKey.PopularWorldwide,
            ListState.Showing(SampleData.stations),
        )
        favourites.put(SampleData.favourites)
        SampleData.sessions.forEach { history.put(it, SampleData.tracks[it].orEmpty()) }
        recordingIndex.put(*SampleData.recordings.toTypedArray())
    }

    /**
     * Fills the Stations home page's lists, each with different [SampleData] stations, as on a
     * phone that has opened the page in the United Kingdom, the settings fake's automatic country.
     * With [refreshFailed], the first list could not be updated.
     */
    fun withHomeSections(refreshFailed: Boolean = false): TestAppGraph = apply {
        val all = SampleData.stations
        stations.put(*all.toTypedArray())
        stations.setList(
            ListKey.PopularInCountry(Country("GB")),
            ListState.Showing(listOf(all[0], all[1], all[4]), refreshFailed),
        )
        stations.setList(ListKey.PopularWorldwide, ListState.Showing(all))
        stations.setList(ListKey.MostVoted, ListState.Showing(listOf(all[3], all[2])))
        stations.setList(ListKey.NewStations, ListState.Showing(all.take(2)))
        references.countriesByStations.value = ListState.Showing(SampleData.countriesByStations)
    }

    /**
     * Chooses Stations as the start page, so that the app opens there with favourites too, where
     * the Automatic start page would open on Favourites: for a test that starts from Stations. Set
     * after any whole [Settings] the test gives.
     */
    fun opensOnStations() = settings.settings.update { it.copy(startPage = StartPage.Stations) }
}
