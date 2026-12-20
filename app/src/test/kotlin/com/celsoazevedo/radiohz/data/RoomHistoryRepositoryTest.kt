package com.celsoazevedo.radiohz.data

import androidx.paging.LoadState
import androidx.paging.testing.asSnapshot
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.testing.PagedListReader
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** docs/data.md, history: sessions, last-heard times, tracks, clearing and the player's writes. */
@RunWith(AndroidJUnit4::class)
class RoomHistoryRepositoryTest {
    private val database = inMemoryDatabase()
    private val dao = database.historyDao()
    private val scope = backgroundWorkScope()
    private var inUse: String? = null
    private val start = Instant.parse("2026-12-06T18:00:00Z")

    private fun history() = RoomHistoryRepository(database, scope) { inUse }

    @Before
    fun store() =
        kotlinx.coroutines.runBlocking {
            database.stationDao().upsert(listOf(stationRow(1), stationRow(2)))
        }

    @After
    fun close() {
        scope.stopAndJoin()
        database.close()
    }

    @Test
    fun aSessionStartsWhenSoundStartsAndIsInProgress() = runTest {
        val history = history()

        val started = history.startSession(ONE, start)

        assertTrue(started.isNew)
        val row = checkNotNull(dao.sessionEntity(started.id))
        assertEquals(start, row.startedAt)
        assertEquals(start, row.lastHeardAt)
        assertNull(row.endedAt)
        assertFalse(row.sentSongInfo)
    }

    @Test
    fun returningWithinFiveMinutesOfTheEndContinuesTheSession() = runTest {
        val history = history()
        val first = history.startSession(ONE, start).id
        history.endSession(first, at(60))

        assertEquals(StartedSession(first, isNew = false), history.startSession(ONE, at(60 + 300)))
        assertNull(dao.sessionEntity(first)?.endedAt)
        history.endSession(first, at(600))
        assertTrue(history.startSession(ONE, at(600 + 301)).isNew)
    }

    @Test
    fun aSessionUnderThirtySecondsIsDroppedAndItsTracksKept() = runTest {
        val history = history()
        val session = history.startSession(ONE, start).id
        history.addTrack(session, at(5), songOf("A - B", "", "")!!)

        history.endSession(session, at(29))

        assertNull(dao.sessionEntity(session))
        assertEquals(listOf("A - B"), history.tracks(null).asSnapshot().map { it.song.text })
        history.endSession(history.startSession(ONE, at(1000)).id, at(1030))
        assertEquals(1, history.sessions().asSnapshot().size)
    }

    @Test
    fun theLastHeardTimeIsWritten() = runTest {
        val history = history()
        val session = history.startSession(ONE, start).id

        assertEquals(session, history.heard(session, at(60)))

        assertEquals(at(60), dao.sessionEntity(session)?.lastHeardAt)
    }

    /** At start-up, sessions a killed app left are ended at their last-heard time, or dropped. */
    @Test
    fun sessionsLeftInProgressAreEndedAtTheirLastHeardTimeWhenTheAppStarts() = runTest {
        val long = dao.insertSession(SessionEntity(0, ONE, start, null, at(3600), true))
        val short = dao.insertSession(SessionEntity(0, TWO, start, null, at(29), false))

        val history = history()
        history.startSession(TWO, at(7200))

        assertEquals(at(3600), dao.sessionEntity(long)?.endedAt)
        assertNull(dao.sessionEntity(short))
    }

    /** Ended at its last-heard time, a session left in progress is kept from 30 seconds on. */
    @Test
    fun aSessionLeftInProgressIsKeptFromThirtySecondsOn() = runTest {
        val thirty = Duration.ofSeconds(30)
        val short =
            dao.insertSession(
                SessionEntity(0, ONE, start, null, start + thirty.minusMillis(1), false),
            )
        val kept = dao.insertSession(SessionEntity(0, TWO, start, null, start + thirty, false))

        history().startSession(ONE, at(7200))

        assertNull(dao.sessionEntity(short))
        assertEquals(start + thirty, dao.sessionEntity(kept)?.endedAt)
    }

    @Test
    fun startingASessionSetsAFavouritesLastPlayedTime() = runTest {
        database.favouriteDao().insert(FavouriteEntity(ONE, 0, Instant.EPOCH, null))

        history().startSession(ONE, start)

        assertEquals(start, database.favouriteDao().favourite(ONE)?.playedAt)
    }

    // Tracks.

    @Test
    fun aSongChangeIsOneTrackWithItsParts() = runTest {
        val history = history()
        val session = history.startSession(ONE, start).id

        history.addTrack(session, at(30), songOf("Miles Davis - So What", "", "")!!)

        val track = history.sessionTracks(session).asSnapshot().single()
        assertEquals(songOf("Miles Davis - So What", "", ""), track.song)
        assertEquals(at(30), track.playedAt)
        assertEquals("Station 1", track.stationName)
        assertTrue(checkNotNull(dao.sessionEntity(session)).sentSongInfo)
    }

    /**
     * Song information from a stream is untrusted text: it is checked and split before it is
     * stored.
     */
    @Test
    fun songInformationIsCheckedBeforeItIsStored() = runTest {
        val history = history()
        val session = history.startSession(ONE, start).id

        history.addTrack(session, at(30), Song("A\u202E - B\u0000", null, null))
        history.addTrack(session, at(60), Song("\u2066 \u0007", null, null))

        assertEquals(
            listOf(Song("A - B", "A", "B")),
            history.tracks(null).asSnapshot().map { it.song },
        )
    }

    /**
     * The station's own parts are dropped with the station's row, so song information is stored as
     * the song whoever passes it on; a song sent again with or without them is the same song.
     */
    @Test
    fun theStationsOwnPartsAreDroppedBeforeTheSongIsStored() = runTest {
        val harbourJazz =
            stationRow(1, "Harbour Jazz").copy(homepage = "https://harbourjazz.example/")
        database.stationDao().upsert(listOf(harbourJazz))
        val history = history()
        val session = history.startSession(ONE, start).id

        history.addTrack(session, at(35), Song("Miles Davis - So What - Harbour Jazz", null, null))
        history.addTrack(
            session,
            at(300),
            Song("Miles Davis - So What - harbourjazz.example", null, null),
        )
        history.addTrack(
            session,
            at(600),
            Song("Stand by Me by Ben E. King - Harbour Jazz on harbourjazz.example", null, null),
        )

        assertEquals(
            listOf(
                Song("Stand by Me by Ben E. King", null, null),
                Song("Miles Davis - So What", "Miles Davis", "So What"),
            ),
            history.tracks(null).asSnapshot().map { it.song },
        )
        assertEquals(listOf(at(600), at(35)), history.tracks(null).asSnapshot().map { it.playedAt })
    }

    /** A repeat of the station's last stored track is ignored, even in a later session. */
    @Test
    fun aRepeatedTitleIsIgnoredButStillMarksSongInformation() = runTest {
        val history = history()
        val first = history.startSession(ONE, start).id
        history.addTrack(first, at(30), songOf("Same", "", "")!!)
        history.endSession(first, at(60))
        val second = history.startSession(ONE, at(3600)).id

        history.addTrack(second, at(3630), songOf("Same", "", "")!!)

        assertEquals(1, history.tracks(ONE).asSnapshot().size)
        assertTrue(checkNotNull(dao.sessionEntity(second)).sentSongInfo)
    }

    // Clearing.

    @Test
    fun clearingListeningHistoryKeepsTheSessionInProgressAndEveryTrackWithoutItsSession() =
        runTest {
            val history = history()
            val ended = history.startSession(ONE, start).id
            history.addTrack(ended, at(30), songOf("Old", "", "")!!)
            history.endSession(ended, at(60))
            val inProgress = history.startSession(TWO, at(100)).id

            history.clearSessions()

            assertEquals(listOf(inProgress), history.sessions().asSnapshot().map { it.id })
            assertEquals(listOf("Old"), history.tracks(null).asSnapshot().map { it.song.text })
            assertEquals(emptyList<Any>(), history.sessionTracks(ended).asSnapshot())
        }

    @Test
    fun clearingTracksKeepsSessionsThatStillSayTheySentSongInformation() = runTest {
        val history = history()
        val session = history.startSession(ONE, start).id
        history.addTrack(session, at(30), songOf("Song", "", "")!!)

        history.clearTracks()

        val kept = checkNotNull(history.session(session).first())
        assertEquals(0, kept.songCount)
        assertTrue(kept.sentSongInfo)
    }

    /**
     * docs/data.md, the station copy: deleting sessions or tracks, selected or all, deletes the
     * stations nothing else refers to with them, but never the station in use.
     */
    @Test
    fun deletingHistoryDeletesTheStationsNothingElseNeeds() = runTest {
        database.stationDao().upsert((3..5).map { stationRow(it) })
        val history = history()
        val sessions =
            listOf(1, 4, 5).map { n ->
                history.startSession(testStationId(n), start).id.also {
                    history.endSession(it, at(60))
                }
            }
        val tracks =
            listOf(2, 3, 5).map {
                dao.insertTrack(TrackEntity(0, testStationId(it), null, start, "Song", null, null))
            }
        inUse = testStationId(4)

        history.deleteSessions(sessions)
        assertEquals(listOf(2, 3, 4, 5), storedStations())
        history.deleteTracks(tracks.take(1))
        assertEquals(listOf(3, 4, 5), storedStations())
        history.clearTracks()
        assertEquals(listOf(4), storedStations())
    }

    private suspend fun storedStations(): List<Int> =
        (1..5).filter { database.stationDao().stationEntity(testStationId(it)) != null }

    /**
     * After Delete history, Recently played no longer shows what was listened to: the favourites
     * keep no last-played time, so they are in "Your order" (docs/data.md, history).
     */
    @Test
    fun deletingListeningHistoryLeavesRecentlyPlayedInYourOrder() = runTest {
        val favourites = database.favouriteDao()
        favourites.insert(FavouriteEntity(ONE, 0, Instant.EPOCH, null))
        favourites.insert(FavouriteEntity(TWO, 1, Instant.EPOCH, null))
        val history = history()
        val session = history.startSession(TWO, start).id
        history.endSession(session, at(600))
        assertEquals(listOf(TWO, ONE), favourites.idsRecentlyPlayed())

        history.clearSessions()
        history.clearTracks()

        assertNull(favourites.favourite(TWO)?.playedAt)
        assertEquals(listOf(ONE, TWO), favourites.idsRecentlyPlayed())
    }

    // The player's writes after an import or Clear listening history.

    @Test
    fun aLastHeardTimeForASessionGoneStartsOneOnTheStationInUse() = runTest {
        val history = history()
        val gone = history.startSession(ONE, start).id
        dao.deleteSessions()
        inUse = ONE

        val replacement = history.heard(gone, at(60))

        assertNotEquals(gone, replacement)
        val row = checkNotNull(dao.sessionEntity(replacement))
        assertEquals(ONE, row.stationId)
        assertEquals(at(60), row.startedAt)
        assertNull(row.endedAt)
        assertEquals(replacement, history.heard(replacement, at(120)))
    }

    @Test
    fun aTrackForASessionGoneStartsOneOnTheStationInUse() = runTest {
        val history = history()
        val gone = history.startSession(ONE, start).id
        dao.deleteSessions()
        inUse = TWO

        val replacement = history.addTrack(gone, at(60), songOf("Song", "", "")!!)

        assertEquals(TWO, dao.sessionEntity(replacement)?.stationId)
        assertEquals(1, history.session(replacement).first()?.songCount)
    }

    @Test
    fun withNoStationInUseAWriteForASessionGoneChangesNothing() = runTest {
        val history = history()
        val gone = history.startSession(ONE, start).id
        dao.deleteSessions()

        assertEquals(gone, history.heard(gone, at(60)))
        assertEquals(gone, history.addTrack(gone, at(60), songOf("Song", "", "")!!))
        assertEquals(emptyList<Any>(), history.sessions().asSnapshot())
        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
    }

    @Test
    fun endingASessionGoneDoesNothing() = runTest {
        val history = history()
        val gone = history.startSession(ONE, start).id
        dao.deleteSessions()
        inUse = ONE

        history.endSession(gone, at(60))

        assertEquals(emptyList<Any>(), history.sessions().asSnapshot())
    }

    /** The flag is written by the first song only: later songs find it set and write nothing. */
    @Test
    fun aSessionIsMarkedAsHavingSentSongInformationOnce() = runTest {
        val history = history()
        val session = history.startSession(ONE, start).id
        val writes = database.countWrites("sessions", "sent_song_info")

        history.addTrack(session, at(60), songOf("A - One", "", "")!!)
        history.addTrack(session, at(120), songOf("A - Two", "", "")!!)
        history.addTrack(session, at(180), songOf("A - Three", "", "")!!)

        assertEquals(1, writes())
        assertTrue(checkNotNull(dao.sessionEntity(session)).sentSongInfo)
    }

    // Scale: lists are paged.

    /** The first page and the one Paging fetches ahead, 50 rows each, not the whole table. */
    @Test
    fun withAHundredThousandTracksOnlyTheFirstPagesAreRead() = runTest {
        val history = history()
        val db = database.openHelper.writableDatabase
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 100000) " +
                "INSERT INTO tracks SELECT i, '$ONE', NULL, i * 1000, 'Song ' || i, NULL, NULL FROM n",
        )

        val page = history.tracks(null).asSnapshot()

        assertEquals(2 * ROWS_PER_PAGE, page.size)
        assertEquals("Song 100000", page.first().song.text)
    }

    /**
     * A jump deep into a list, as when the screen restores a place far down, reads that place
     * directly: Room counts the list again and reads the page there and those either side of it,
     * rather than every page on the way.
     */
    @Test
    fun aJumpDeepIntoTracksReadsThePlaceNotEveryPageOnTheWay() = runTest {
        val statements = CopyOnWriteArrayList<String>()
        val counted =
            Room.inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    RadioHzDatabase::class.java,
                )
                .setQueryCallback({ sql, _ -> statements += sql }, Runnable::run)
                .build()
        counted.stationDao().upsert(listOf(stationRow(1)))
        counted.openHelper.writableDatabase.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 10000) " +
                "INSERT INTO tracks SELECT i, '$ONE', NULL, i * 1000, 'Song ' || i, NULL, NULL FROM n",
        )
        val counts = { statements.count { it.startsWith("SELECT COUNT(*) FROM ( $TRACKS") } }
        val pages = {
            statements.count { it.startsWith("SELECT * FROM ( $TRACKS") && " LIMIT " in it }
        }

        PagedListReader.read(RoomHistoryRepository(counted, scope) { null }.tracks(null)) {
            states.first { it is ListState.Showing }
            assertEquals(listOf(1, 1), listOf(counts(), pages()))

            get(DEEP)
            combine(loadStateFlow.filterNotNull(), onPagesUpdatedFlow.onStart { emit(Unit) }) {
                    states,
                    _ ->
                    states.source
                }
                .first { source ->
                    peek(DEEP) != null &&
                        listOf(source.refresh, source.prepend, source.append).none {
                            it is LoadState.Loading
                        }
                }

            assertEquals("Song ${10000 - DEEP}", peek(DEEP)?.song?.text)
            assertEquals("Counted again once", 2, counts())
            assertTrue("Pages read: ${pages()}", pages() <= 4)
        }
        counted.close()
    }

    private fun at(seconds: Long): Instant = start.plus(Duration.ofSeconds(seconds))

    private companion object {
        val ONE = testStationId(1)
        val TWO = testStationId(2)

        /** A row far down the 10,000 tracks of the jump test. */
        const val DEEP = 9000

        /** How the tracks' query begins (HistoryDao). */
        const val TRACKS = "SELECT t.id, t.played_at"
    }
}
