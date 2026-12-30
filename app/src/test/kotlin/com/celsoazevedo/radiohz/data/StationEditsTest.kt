package com.celsoazevedo.radiohz.data

import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.api.storedKey
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.db.ListEntity
import com.celsoazevedo.radiohz.data.db.ListEntryEntity
import com.celsoazevedo.radiohz.data.db.RecordingEntity
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationEditEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.validation.RecordingFileName
import com.celsoazevedo.radiohz.data.validation.recordingFileName
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.time.Duration
import java.time.LocalDateTime
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md, station edits: every read of a station for display applies the user's edit, in the
 * one place the SQL joins them; raw reads, the refreshes and the Icecast directory's updates leave
 * it alone; an edited station is never swept; a search on the phone finds it by either name.
 */
@RunWith(AndroidJUnit4::class)
class StationEditsTest {
    private val database = inMemoryDatabase()
    private val dao = database.stationDao()
    private val time = TestTime()
    private val server = ApiTestServer()
    private val scope = backgroundWorkScope()
    private val gate = refreshGate(database, time)
    private val api = server.api(database, time)
    private var inUse: String? = null
    private val lists = StationLists(database, api, gate, { time.now }) { inUse }
    private val stations =
        RoomStationRepository(
            database,
            api,
            lists,
            gate,
            playReports(database, api, gate, time),
            scope,
            flowOf(true),
        )
    private val favourites = RoomFavouriteRepository(database, api) { time.now }
    private val history = RoomHistoryRepository(database, scope) { inUse }
    private val recordings = RoomRecordingIndex(database)
    private val folder = createTempDirectory("own_logos").toFile()
    private val own =
        RoomOwnStationRepository(database, OwnLogos({ folder }), { time.now }) { inUse }
    private val edits = RoomStationEditRepository(database)

    @After
    fun close() {
        scope.stopAndJoin()
        server.close()
        database.close()
        folder.deleteRecursively()
    }

    // Applied on read.

    @Test
    fun aStationIsReadAsEditedAndAsItsSourceHasIt() = runTest {
        dao.upsert(listOf(RIVERSIDE))
        edits.save(RIVERSIDE.id, "Riverside", LOGO, "")

        val shown = stations.station(RIVERSIDE.id).first()

        assertEquals(EDITED, shown)
        assertEquals(RIVERSIDE, dao.stationEntity(RIVERSIDE.id))
        val both = edits.station(RIVERSIDE.id).first()
        assertEquals(RIVERSIDE.toModel(), both?.original)
        assertEquals(EDITED, both?.shown)
    }

    @Test
    fun aListAndItsSectionShowTheEdit() = runTest {
        saveList(GB, listOf(stationRow(1), RIVERSIDE, stationRow(3)))
        edit()

        val section = (stations.section(GB).first { it is ListState.Showing } as ListState.Showing)
        val list = stations.stations(GB).asSnapshot()

        assertEquals(EDITED, section.items[1])
        assertEquals(EDITED, list[1])
        assertEquals(stationRow(3).toModel(), list[2])
    }

    @Test
    fun aSearchsRowsShowTheEdit() = runTest {
        dao.upsert(listOf(RIVERSIDE))
        edit()
        server.enqueue(stationsJson(listOf(2)))

        val shown = stations.stations(ListKey.Search(text = "river")).asSnapshot()

        assertEquals(listOf(EDITED.id, testStationId(2)), shown.map { it.id })
        assertEquals(EDITED, shown.first())
    }

    /**
     * An entry of the Icecast directory's list that a search shows, whose copy the user edited,
     * shows the edit: here the copy's names do not hold the words in order, so the entry, which
     * holds them as the starts of its words, is what the search shows.
     */
    @Test
    fun anIcecastEntryShowsTheEditOfItsCopy() = runTest {
        database.icecastDao().insertEntries(listOf(entry("Café Jazz Lounge", "MP3")))
        stations.copyIcecastEntry(NIGHT_OWL)
        edits.save(NIGHT_OWL, "Owl", LOGO, "https://owl.example/")
        // Two words that find nothing are asked again as typed.
        server.enqueue("[]")
        server.enqueue("[]")

        val shown = stations.stations(ListKey.Search(text = "jazz caf")).asSnapshot().single()

        assertEquals(NIGHT_OWL, shown.id)
        assertEquals("Owl", shown.name)
        assertEquals(LOGO, shown.favicon)
        assertEquals("https://owl.example/", shown.homepage)
    }

    /**
     * Favourites show the edit in every sort, and the Name sort orders by the name shown, in the
     * UNICODE collation, so that an accented name goes with its letter whatever its case: in
     * SQLite's own order "Zeta" would come first.
     */
    @Test
    fun favouritesShowTheEditAndSortByTheNameShown() = runTest {
        dao.upsert(listOf(stationRow(1, "Zeta"), stationRow(2, "alpha"), RIVERSIDE))
        edits.save(RIVERSIDE.id, "émile", "", "")
        listOf(1, 2, 7).forEach { favourites.add(testStationId(it)) }

        for (sort in FavouritesSort.entries) {
            val shown = favourites.favourites(sort).first().map { it.station }
            assertEquals(sort.name, "émile", shown.single { it.id == RIVERSIDE.id }.name)
        }
        assertEquals(
            listOf("alpha", "émile", "Zeta"),
            favourites.favourites(FavouritesSort.Name).first().map { it.station.name },
        )
        favourites.move(testStationId(1), 0, FavouritesSort.Name)
        assertEquals(
            listOf("Zeta", "alpha", "émile"),
            favourites.favourites(FavouritesSort.YourOrder).first().map { it.station.name },
        )
    }

    @Test
    fun historyAndRecordingsShowTheEdit() = runTest {
        dao.upsert(listOf(RIVERSIDE))
        edit()
        val at = time.now
        val session =
            database
                .historyDao()
                .insertSession(SessionEntity(0, RIVERSIDE.id, at, at, at, sentSongInfo = true))
        database
            .historyDao()
            .insertTrack(TrackEntity(0, RIVERSIDE.id, session, at, "Song", null, null))
        database
            .recordingDao()
            .insert(
                RecordingEntity(
                    0,
                    RIVERSIDE.id,
                    at,
                    1000,
                    1000,
                    "mp3",
                    "content://media/1",
                    "a.mp3",
                    false,
                    "phone",
                    "external_primary",
                ),
            )

        assertEquals(EDITED, history.session(session).first()?.station)
        assertEquals(EDITED, history.sessions().asSnapshot().single().station)
        assertEquals("Riverside", history.tracks(null).asSnapshot().single().stationName)
        assertEquals("Riverside", history.tracks(RIVERSIDE.id).asSnapshot().single().stationName)
        assertEquals("Riverside", history.sessionTracks(session).asSnapshot().single().stationName)
        assertEquals(EDITED, recordings.recordings.first().single().station)
    }

    /** The stations at the same address, on Save of a station the user adds, show the edit. */
    @Test
    fun theFavouritesAtAnAddressShowTheEdit() = runTest {
        dao.upsert(listOf(RIVERSIDE))
        favourites.add(RIVERSIDE.id)
        edit()

        assertEquals(listOf(EDITED), own.sameAddress(RIVERSIDE.url))
    }

    /** A recording made since the edit is named by the edited name, and found by it again. */
    @Test
    fun aRecordingIsFoundAgainByEitherName() = runTest {
        dao.upsert(listOf(RIVERSIDE))
        edit()
        val at = LocalDateTime.parse("2026-12-06T18:30:00")

        for (name in listOf("Riverside", RIVERSIDE.name)) {
            val file = RecordingFileName(at, "mp3", recordingFileName(at, name, "mp3"))
            assertEquals(name, RIVERSIDE.id, recordings.stationOf(file))
        }
    }

    // Never touched by updates.

    /** A list's refresh writes the source's fields; the edit stays on top of them. */
    @Test
    fun aRefreshKeepsTheEditAndAFieldNotEditedFollowsTheSource() = runTest {
        server.enqueue(stationsJson(listOf(7)))
        stations.section(GB).first { it is ListState.Showing }
        edits.save(RIVERSIDE.id, "Riverside", "", "")
        server.enqueue("[" + stationJson(7, "Riverside FM 96.4") + "]")
        time.advance(Duration.ofMinutes(1))

        stations.retry(GB)

        val shown = stations.station(RIVERSIDE.id).first()
        assertEquals("Riverside", shown?.name)
        assertEquals("https://stream.example/7", shown?.urlResolved)
        assertEquals("Riverside FM 96.4", dao.stationEntity(RIVERSIDE.id)?.name)
        assertEquals("Riverside", dao.edit(RIVERSIDE.id)?.name)
    }

    @Test
    fun theFavouritesReCheckAndARefreshAfterAFailedPlayKeepTheEdit() = runTest {
        dao.upsert(listOf(RIVERSIDE))
        favourites.add(RIVERSIDE.id)
        edit()
        server.enqueue("[" + stationJson(7, "Re-checked") + "]")
        server.enqueue("[" + stationJson(7, "Refreshed") + "]")

        favourites.recheck()
        assertEquals("Re-checked", dao.stationEntity(RIVERSIDE.id)?.name)
        assertEquals(EDITED.name, stations.station(RIVERSIDE.id).first()?.name)

        stations.refreshStation(RIVERSIDE.id)
        assertEquals("Refreshed", dao.stationEntity(RIVERSIDE.id)?.name)
        assertEquals(EDITED.name, stations.station(RIVERSIDE.id).first()?.name)
        assertEquals(EDITED.favicon, stations.station(RIVERSIDE.id).first()?.favicon)
    }

    /** An update of the Icecast directory's list renames a copy underneath the user's name. */
    @Test
    fun anIcecastUpdateKeepsTheEditAndAFieldNotEditedFollowsIt() = runTest {
        database.icecastDao().insertEntries(listOf(entry("Night Owl", "MP3")))
        stations.copyIcecastEntry(NIGHT_OWL)
        edits.save(NIGHT_OWL, "Owl", "", "")
        database.icecastDao().deleteEntries()
        database.icecastDao().insertEntries(listOf(entry("Night Owl Radio", "AAC")))

        database.icecastDao().refreshCopies()

        val shown = stations.station(NIGHT_OWL).first()
        assertEquals("Owl", shown?.name)
        assertEquals("AAC", shown?.codec)
        assertEquals("Night Owl Radio", dao.stationEntity(NIGHT_OWL)?.name)
    }

    // The sweep.

    @Test
    fun clearCacheAndPruningNeverDeleteAnEditedStation() = runTest {
        saveList(GB, listOf(stationRow(1), RIVERSIDE))
        edit()

        lists.deleteAll()
        assertNull(dao.stationEntity(testStationId(1)))
        assertNotNull(dao.stationEntity(RIVERSIDE.id))

        saveList(GB, listOf(RIVERSIDE))
        time.advance(Duration.ofDays(31))
        lists.pruneOldLists()
        assertNotNull(dao.stationEntity(RIVERSIDE.id))

        edits.reset(RIVERSIDE.id)
        lists.pruneOldLists()
        assertNull(dao.stationEntity(RIVERSIDE.id))
    }

    /**
     * Undo of a favourite removed while edited, after the edit was reset and Clear cache deleted
     * the row, writes the row back as its source had it, never with the edit in it.
     */
    @Test
    fun undoOfAFavouriteNeverWritesTheEditIntoTheStationsRow() = runTest {
        dao.upsert(listOf(RIVERSIDE))
        favourites.add(RIVERSIDE.id)
        edit()
        val removed = checkNotNull(favourites.remove(RIVERSIDE.id))
        assertEquals(EDITED, removed.station)

        edits.reset(RIVERSIDE.id)
        lists.deleteAll()
        assertNull(dao.stationEntity(RIVERSIDE.id))
        favourites.restore(removed)

        assertEquals(RIVERSIDE, dao.stationEntity(RIVERSIDE.id))
        assertEquals(
            listOf(RIVERSIDE.toModel()),
            favourites.favourites(YOUR_ORDER).first().map { it.station },
        )
    }

    // Search.

    /**
     * A search on the phone looks through the stations of radio-browser's the user named, as well
     * as the saved ones: each found by its source's name or the user's, sorted by the name shown.
     */
    @Test
    fun aSearchFindsAStationByTheUsersNameOrItsSources() = runTest {
        dao.upsert(
            listOf(
                RIVERSIDE,
                stationRow(8, "Night jazz").copy(source = StoredSource.ICECAST),
                stationRow(9, "Morning Show"),
            ),
        )
        edits.save(RIVERSIDE.id, "Bristol Jazz", "", "")
        edits.save(testStationId(8), "Owls", "", "")
        edits.save(testStationId(9), "Breakfast", "", "")

        assertEquals(listOf(RIVERSIDE.id, testStationId(8)), onThePhone("jazz"))
        assertEquals(listOf(RIVERSIDE.id), onThePhone("riverside"))
        assertEquals(listOf(testStationId(9)), onThePhone("breakfast"))
        assertEquals(listOf(testStationId(8)), onThePhone("owls"))
    }

    // The repository.

    @Test
    fun saveKeepsOnlyWhatDiffersFromTheSourceAndResetGivesItBack() = runTest {
        val sourced = RIVERSIDE.copy(homepage = "https://riverside.example/")
        dao.upsert(listOf(sourced))

        edits.save(
            RIVERSIDE.id,
            "  Riverside  FM 96.4 - Best Hits! ",
            " ",
            "https://riverside.example",
        )
        assertNull(dao.edit(RIVERSIDE.id))

        edits.save(RIVERSIDE.id, "", "HTTPS://LOGO.example/a.png", "")
        val edit = StationEditEntity(RIVERSIDE.id, null, "https://logo.example/a.png", "")
        assertEquals(edit, dao.edit(RIVERSIDE.id))
        assertEquals("", stations.station(RIVERSIDE.id).first()?.homepage)

        val removed = edits.reset(RIVERSIDE.id)
        assertNull(dao.edit(RIVERSIDE.id))
        assertNull(edits.reset(RIVERSIDE.id))
        edits.restore(checkNotNull(removed))
        assertEquals(edit, dao.edit(RIVERSIDE.id))
    }

    @Test
    fun aStationTheUserAddedOrOneNotStoredIsNeverEdited() = runTest {
        val mine = stationRow(5, "Mine").copy(source = StoredSource.OWN)
        dao.upsert(listOf(mine))

        edits.save(mine.id, "Yours", "", "")
        edits.save(testStationId(6), "Nowhere", "", "")
        edits.restore(StationEdit(mine.id, name = "Yours"))
        edits.restore(StationEdit(testStationId(6), name = "No"))

        assertNull(dao.edit(mine.id))
        assertNull(dao.edit(testStationId(6)))
    }

    /** The edit as shown on the phone. */
    private suspend fun edit() = edits.save(RIVERSIDE.id, "Riverside", LOGO, "")

    private suspend fun onThePhone(text: String): List<String> {
        server.enqueue("[]")
        return stations.stations(ListKey.Search(text = text)).asSnapshot().map { it.id }
    }

    private suspend fun saveList(list: ListKey, rows: List<StationEntity>) {
        dao.upsert(rows)
        val key = storedKey(list)
        val id = dao.list(key)?.id ?: dao.insertList(ListEntity(0, key, time.now, time.now, null))
        dao.deleteEntries(id)
        dao.insertEntries(rows.mapIndexed { i, station -> ListEntryEntity(id, i, station.id) })
    }

    private fun entry(name: String, codec: String) =
        IcecastEntryEntity(0, NIGHT_OWL, name, "https://owl.example/live", "", codec, 64)

    private companion object {
        val GB = ListKey.PopularInCountry(Country("GB"))
        val YOUR_ORDER = FavouritesSort.YourOrder
        const val LOGO = "https://logo.example/riverside.png"
        val NIGHT_OWL = testStationId(20)

        /** A station of radio-browser's, as stored from its JSON (stationJson). */
        val RIVERSIDE: StationEntity =
            stationRow(7, "Riverside FM 96.4 - Best Hits!")
                .copy(urlResolved = "https://stream.example/7")

        val EDITED: Station = RIVERSIDE.toModel().copy(name = "Riverside", favicon = LOGO)
    }
}
