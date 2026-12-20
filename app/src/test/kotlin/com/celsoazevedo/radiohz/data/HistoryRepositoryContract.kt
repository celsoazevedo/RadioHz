package com.celsoazevedo.radiohz.data

import androidx.paging.testing.asSnapshot
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What screens and the player rely on from a [HistoryRepository]: the KDoc of the interface and
 * docs/data.md, history. Written once, run against the fake and the real repository
 * (docs/testing.md, contract tests). Each test starts from no history, with [jazz] and [talk]
 * stored and [jazz] a favourite.
 */
abstract class HistoryRepositoryContract {
    protected abstract val history: HistoryRepository

    /** The favourites of the same data, to see the last-played time History sets. */
    protected abstract val favourites: FavouriteRepository

    /** Stores [stations] as rows the app knows. */
    protected abstract suspend fun givenStored(vararg stations: Station)

    private val jazz = SampleData.harbourJazz
    private val talk = SampleData.meadowTalk

    private suspend fun arrange() {
        givenStored(jazz, talk)
        favourites.add(jazz.id)
    }

    @Test
    fun aSessionIsInProgressUntilItEnds() = runTest {
        arrange()
        val started = history.startSession(jazz.id, at(0))

        assertTrue(started.isNew)
        assertEquals(
            Session(started.id, jazz, at(0), null, 0, false),
            history.session(started.id).first(),
        )

        history.endSession(started.id, at(60))

        assertEquals(at(60), history.session(started.id).first()?.endedAt)
    }

    @Test
    fun sessionsAreNewestFirst() = runTest {
        arrange()
        val first = listen(jazz, from = 0, to = 60)
        val second = listen(talk, from = 120, to = 200)

        assertEquals(listOf(second, first), history.sessions().asSnapshot().map { it.id })
    }

    @Test
    fun returningWithinFiveMinutesContinuesTheSession() = runTest {
        arrange()
        val first = listen(jazz, from = 0, to = 60)

        val again = history.startSession(jazz.id, at(60 + 4 * 60))

        assertEquals(StartedSession(first, isNew = false), again)
        assertNull(history.session(first).first()?.endedAt)
        assertEquals(1, history.sessions().asSnapshot().size)
    }

    @Test
    fun returningLaterStartsANewSession() = runTest {
        arrange()
        val first = listen(jazz, from = 0, to = 60)

        val later = history.startSession(jazz.id, at(60 + 6 * 60))

        assertTrue(later.isNew)
        assertNotEquals(first, later.id)
    }

    @Test
    fun anotherStationStartsANewSession() = runTest {
        arrange()
        listen(jazz, from = 0, to = 60)

        assertTrue(history.startSession(talk.id, at(90)).isNew)
    }

    @Test
    fun aSessionUnderThirtySecondsIsDropped() = runTest {
        arrange()
        val started = history.startSession(jazz.id, at(0))

        history.endSession(started.id, at(20))

        assertNull(history.session(started.id).first())
        assertEquals(emptyList<Session>(), history.sessions().asSnapshot())
    }

    @Test
    fun startingASessionSetsTheFavouritesLastPlayedTime() = runTest {
        arrange()
        history.startSession(jazz.id, at(0))
        history.startSession(talk.id, at(10))

        val favourite =
            favourites.favourites(FavouritesSort.YourOrder).first { it.single().playedAt != null }
        assertEquals(at(0), favourite.single().playedAt)
    }

    @Test
    fun songsAreCountedAndListedNewestFirst() = runTest {
        arrange()
        val session = history.startSession(jazz.id, at(0)).id
        history.addTrack(session, at(30), song("Ana Ferreira - Night Ferry"))
        history.addTrack(session, at(90), song("Unsplit station text"))

        assertEquals(2, history.session(session).first()?.songCount)
        assertEquals(
            listOf("Unsplit station text", "Ana Ferreira - Night Ferry"),
            history.sessionTracks(session).asSnapshot().map { it.song.text },
        )
        val newest = history.tracks(null).asSnapshot().first()
        assertEquals(song("Unsplit station text"), newest.song)
        assertEquals(at(90), newest.playedAt)
        assertEquals(jazz.name, newest.stationName)
    }

    @Test
    fun blankAndRepeatedSongsAreIgnored() = runTest {
        arrange()
        val session = history.startSession(jazz.id, at(0)).id
        history.addTrack(session, at(30), song("Ana Ferreira - Night Ferry"))
        history.addTrack(session, at(60), song("Ana Ferreira - Night Ferry"))
        history.addTrack(session, at(62), song("   "))
        history.addTrack(session, at(65), song("Lina Saleh - Sunrise"))
        history.addTrack(session, at(68), song("Lina Saleh - Sunrise"))

        assertEquals(
            listOf("Lina Saleh - Sunrise", "Ana Ferreira - Night Ferry"),
            history.sessionTracks(session).asSnapshot().map { it.song.text },
        )
        assertEquals(at(65), history.sessionTracks(session).asSnapshot().first().playedAt)
        assertEquals(2, history.session(session).first()?.songCount)
    }

    /**
     * The player passes on only titles that stayed 60 seconds, each with the time it played, so
     * every title given is stored at its own time, however close to the station's last track.
     */
    @Test
    fun everyTitleGivenIsStoredAtItsOwnTime() = runTest {
        arrange()
        val session = history.startSession(jazz.id, at(0)).id
        history.addTrack(session, at(30), song("Harbour Jazz jingle"))
        history.addTrack(session, at(35), song("Ana Ferreira - Night Ferry"))
        history.addTrack(session, at(35), song("Lina Saleh - Sunrise"))
        history.addTrack(session, at(45), song("Karim Haddad - Dunes"))

        val tracks = history.sessionTracks(session).asSnapshot()
        assertEquals(
            listOf(
                "Karim Haddad - Dunes",
                "Lina Saleh - Sunrise",
                "Ana Ferreira - Night Ferry",
                "Harbour Jazz jingle",
            ),
            tracks.map { it.song.text },
        )
        assertEquals(listOf(at(45), at(35), at(35), at(30)), tracks.map { it.playedAt })
        assertEquals(4, history.session(session).first()?.songCount)
    }

    /**
     * A track stays with the session that heard it: the track of a session dropped as too short is
     * kept without a session, and the next session counts only its own.
     */
    @Test
    fun aTrackStaysWithTheSessionThatHeardIt() = runTest {
        arrange()
        val dropped = history.startSession(jazz.id, at(0)).id
        history.addTrack(dropped, at(15), song("Harbour Jazz jingle"))
        history.endSession(dropped, at(20))

        val session = history.startSession(jazz.id, at(22)).id
        history.addTrack(session, at(24), song("Ana Ferreira - Night Ferry"))

        val kept = checkNotNull(history.session(session).first())
        assertEquals(1, kept.songCount)
        assertTrue(kept.sentSongInfo)
        assertEquals(
            listOf("Ana Ferreira - Night Ferry", "Harbour Jazz jingle"),
            history.tracks(null).asSnapshot().map { it.song.text },
        )
    }

    @Test
    fun onlySongInformationThatIsNotBlankMarksTheSessionAsSendingSome() = runTest {
        arrange()
        val silent = history.startSession(jazz.id, at(0)).id
        history.addTrack(silent, at(30), song(""))
        val chatty = history.startSession(talk.id, at(0)).id
        history.addTrack(chatty, at(30), song("Morning news"))

        assertFalse(checkNotNull(history.session(silent).first()).sentSongInfo)
        assertTrue(checkNotNull(history.session(chatty).first()).sentSongInfo)
    }

    @Test
    fun tracksCanBeFilteredToOneStation() = runTest {
        arrange()
        history.addTrack(history.startSession(jazz.id, at(0)).id, at(30), song("Jazz song"))
        history.addTrack(history.startSession(talk.id, at(0)).id, at(40), song("Talk item"))

        assertEquals(
            listOf("Talk item", "Jazz song"),
            history.tracks(null).asSnapshot().map { it.song.text },
        )
        assertEquals(listOf("Jazz song"), history.tracks(jazz.id).asSnapshot().map { it.song.text })
    }

    @Test
    fun clearSessionsKeepsTheSessionInProgressAndEveryTrack() = runTest {
        arrange()
        val ended = listen(jazz, from = 0, to = 60, songs = listOf("Old song"))
        val inProgress = history.startSession(talk.id, at(100)).id
        history.addTrack(inProgress, at(130), song("New item"))

        history.clearSessions()

        assertNull(history.session(ended).first())
        assertEquals(listOf(inProgress), history.sessions().asSnapshot().map { it.id })
        assertEquals(
            listOf("New item", "Old song"),
            history.tracks(null).asSnapshot().map { it.song.text },
        )
    }

    /**
     * Keep history (docs/data.md, retention): the sessions that ended before the cutoff go with the
     * tracks heard before it; a session ending after it, the one in progress and later tracks stay.
     */
    @Test
    fun deleteOlderThanDeletesTheSessionsEndedAndTracksHeardBeforeTheCutoff() = runTest {
        arrange()
        val old = listen(jazz, from = 0, to = 600, songs = listOf("Old song", "Old too"))
        val across = listen(talk, from = 1_000, to = 3_000, songs = listOf("Before", "After"))
        val recent = listen(jazz, from = 4_000, to = 4_600, songs = listOf("Recent song"))
        val inProgress = history.startSession(talk.id, at(500)).id

        history.deleteOlderThan(at(1_030))

        assertNull(history.session(old).first())
        assertEquals(
            setOf(across, recent, inProgress),
            history.sessions().asSnapshot().map { it.id }.toSet(),
        )
        assertEquals(
            listOf("Recent song", "After"),
            history.tracks(null).asSnapshot().map { it.song.text },
        )
    }

    /** After Clear tracks, a session that had songs shows its times without a count. */
    @Test
    fun clearTracksKeepsTheSessionsWithoutTheirSongs() = runTest {
        arrange()
        val session = listen(jazz, from = 0, to = 60, songs = listOf("A song"))

        history.clearTracks()

        val kept = checkNotNull(history.session(session).first())
        assertEquals(0, kept.songCount)
        assertTrue(kept.sentSongInfo)
        assertEquals(emptyList<Song>(), history.tracks(null).asSnapshot().map { it.song })
    }

    @Test
    fun deleteSessionsDeletesThoseNamedButNeverTheOneInProgressAndKeepsTheirTracks() = runTest {
        arrange()
        val first = listen(jazz, from = 0, to = 60, songs = listOf("Old song"))
        val second = listen(talk, from = 1_000, to = 1_060)
        val inProgress = history.startSession(jazz.id, at(2_000)).id

        assertEquals(setOf(first, second), history.endedSessionIds().toSet())

        history.deleteSessions(listOf(first, inProgress, 999_999))

        assertEquals(
            listOf(inProgress, second),
            history.sessions().asSnapshot().map { it.id },
        )
        assertEquals(listOf("Old song"), history.tracks(null).asSnapshot().map { it.song.text })
    }

    @Test
    fun deleteTracksDeletesThoseNamedAndKeepsTheSessions() = runTest {
        arrange()
        val jazzSession = listen(jazz, from = 0, to = 200, songs = listOf("One", "Two"))
        listen(talk, from = 1_000, to = 1_100, songs = listOf("Talk item"))
        val all = history.trackIds(null)
        val jazzTracks = history.trackIds(jazz.id)

        assertEquals(3, all.size)
        assertEquals(2, jazzTracks.size)

        history.deleteTracks(jazzTracks + 999_999)

        assertEquals(listOf("Talk item"), history.tracks(null).asSnapshot().map { it.song.text })
        assertEquals(0, history.session(jazzSession).first()?.songCount)
    }

    /**
     * Delete history's listening history (docs/data.md, history): no favourite keeps a last-played
     * time but the station whose session is in progress, from that session's start.
     */
    @Test
    fun clearSessionsLeavesOnlyTheLastPlayedTimeOfTheSessionInProgress() = runTest {
        arrange()
        favourites.add(talk.id)
        listen(jazz, from = 0, to = 60)
        history.startSession(talk.id, at(100))

        history.clearSessions()

        assertEquals(mapOf(jazz.id to null, talk.id to at(100)), playedAt())
    }

    /**
     * Keep history (docs/data.md, retention): a last-played time before the cutoff goes, unless a
     * session left started then; a later one stays.
     */
    @Test
    fun deleteOlderThanClearsTheLastPlayedTimesBeforeTheCutoff() = runTest {
        arrange()
        favourites.add(talk.id)
        listen(jazz, from = 0, to = 600)
        listen(talk, from = 2_000, to = 2_600)

        history.deleteOlderThan(at(1_000))

        assertEquals(mapOf(jazz.id to null, talk.id to at(2_000)), playedAt())

        history.deleteOlderThan(at(2_300))

        assertEquals(mapOf(jazz.id to null, talk.id to at(2_000)), playedAt())
    }

    /**
     * Deleting selected sessions (docs/data.md, history): a favourite with a session deleted takes
     * the start of its latest session left, or none; the others keep theirs.
     */
    @Test
    fun deleteSessionsTakesTheLastPlayedTimeFromTheLatestSessionLeft() = runTest {
        arrange()
        favourites.add(talk.id)
        listen(jazz, from = 0, to = 60)
        val later = listen(jazz, from = 1_000, to = 1_060)
        val talkSession = listen(talk, from = 2_000, to = 2_060)

        history.deleteSessions(listOf(later))

        assertEquals(mapOf(jazz.id to at(0), talk.id to at(2_000)), playedAt())

        history.deleteSessions(listOf(talkSession))

        assertEquals(mapOf(jazz.id to at(0), talk.id to null), playedAt())
    }

    /** More IDs than SQLite takes in one statement on Android 10. */
    @Test
    fun deletesTakeManyIds() = runTest {
        arrange()
        val session = history.startSession(jazz.id, at(0)).id
        repeat(1_200) { history.addTrack(session, at(20L * it), song("Song $it")) }
        history.endSession(session, at(30_000))

        history.deleteTracks(history.trackIds(null))
        history.deleteSessions(history.endedSessionIds())

        assertEquals(emptyList<Long>(), history.trackIds(null))
        assertEquals(emptyList<Long>(), history.endedSessionIds())
    }

    /** The player's writes never fail because history changed under it (docs/data.md, history). */
    @Test
    fun writesForASessionThatNoLongerExistsStartANewOneOnTheSameStation() = runTest {
        arrange()
        val gone = listen(jazz, from = 0, to = 60)
        history.clearSessions()

        val afterHeard = history.heard(gone, at(120))
        val afterTrack = history.addTrack(afterHeard, at(150), song("A song"))

        assertNotEquals(gone, afterHeard)
        assertEquals(afterHeard, afterTrack)
        val session = checkNotNull(history.session(afterHeard).first())
        assertEquals(jazz, session.station)
        assertNull(session.endedAt)
        assertEquals(1, session.songCount)
    }

    @Test
    fun endingASessionThatNoLongerExistsDoesNothing() = runTest {
        arrange()
        val gone = listen(jazz, from = 0, to = 60)
        history.clearSessions()

        history.endSession(gone, at(120))

        assertEquals(emptyList<Session>(), history.sessions().asSnapshot())
    }

    // Times that go backwards: a clock set back, or history restored from another phone. A gap
    // counts as inside a window only when it is not negative.

    /** Returning at the moment the last session ended is a gap of 0: it continues. */
    @Test
    fun returningAtTheMomentTheSessionEndedContinuesIt() = runTest {
        arrange()
        val first = listen(jazz, from = 0, to = 60)

        assertEquals(StartedSession(first, isNew = false), history.startSession(jazz.id, at(60)))
    }

    @Test
    fun returningBeforeTheLastSessionEndedStartsANewSession() = runTest {
        arrange()
        val first = listen(jazz, from = 0, to = 600)

        val earlier = history.startSession(jazz.id, at(300))

        assertTrue(earlier.isNew)
        assertNotEquals(first, earlier.id)
        assertEquals(at(600), history.session(first).first()?.endedAt)
    }

    /**
     * A session whose start is after the time it ends at ends at its last-heard time instead of
     * being dropped; a last-heard time earlier than the one stored is not kept.
     */
    @Test
    fun aSessionEndedBeforeItStartedEndsAtItsLastHeardTime() = runTest {
        arrange()
        val session = history.startSession(jazz.id, at(0)).id
        history.heard(session, at(600))
        history.heard(session, at(-3000))

        history.endSession(session, at(-2400))

        val kept = checkNotNull(history.session(session).first())
        assertEquals(at(0), kept.startedAt)
        assertEquals(at(600), kept.endedAt)
    }

    /** A session that ends at the moment it started lasts 0 seconds: too short, it is dropped. */
    @Test
    fun aSessionIsDroppedOnlyWhenItLastsFromZeroToThirtySeconds() = runTest {
        arrange()
        val none = history.startSession(jazz.id, at(0)).id
        history.endSession(none, at(0))
        val thirty = history.startSession(talk.id, at(0)).id
        history.endSession(thirty, at(30))

        assertNull(history.session(none).first())
        assertEquals(at(30), history.session(thirty).first()?.endedAt)
    }

    /**
     * The clock set back an hour between two listens: the first session is kept, the second is a
     * new one with its own songs, and neither is deleted.
     */
    @Test
    fun aClockSetBackKeepsTheEarlierSessionAndStartsANewOne() = runTest {
        arrange()
        // Half an hour, with a song.
        val first = listen(jazz, from = 0, to = 1800, songs = listOf("Ana Ferreira - Night Ferry"))

        // Set back an hour, the clock now says 55 minutes before the first session started.
        val second = history.startSession(jazz.id, at(-3300))
        history.addTrack(second.id, at(-3000), song("Lina Saleh - Sunrise"))
        history.addTrack(second.id, at(-2900), song("Karim Haddad - Dunes"))
        history.endSession(second.id, at(-1200))

        assertTrue(second.isNew)
        assertNotEquals(first, second.id)
        val firstKept = checkNotNull(history.session(first).first())
        assertEquals(at(1800), firstKept.endedAt)
        assertEquals(1, firstKept.songCount)
        val secondKept = checkNotNull(history.session(second.id).first())
        assertEquals(at(-3300), secondKept.startedAt)
        assertEquals(at(-1200), secondKept.endedAt)
        assertEquals(2, secondKept.songCount)
    }

    /**
     * A clock that ran a day ahead and then came back: the session dated in the future is not
     * continued, its future track does not swallow the songs heard now, and the new session is
     * kept.
     */
    @Test
    fun historyDatedInTheFutureSwallowsNothingHeardNow() = runTest {
        arrange()
        val future = history.startSession(jazz.id, at(DAY)).id
        history.addTrack(future, at(DAY + 60), song("Ana Ferreira - Night Ferry"))
        history.endSession(future, at(DAY + 600))

        val now = history.startSession(jazz.id, at(0))
        history.addTrack(now.id, at(30), song("Lina Saleh - Sunrise"))
        history.addTrack(now.id, at(90), song("Karim Haddad - Dunes"))
        history.endSession(now.id, at(2400))

        assertTrue(now.isNew)
        val kept = checkNotNull(history.session(now.id).first())
        assertEquals(at(2400), kept.endedAt)
        assertEquals(2, kept.songCount)
        assertEquals(3, history.tracks(jazz.id).asSnapshot().size)
        assertEquals(at(DAY + 600), history.session(future).first()?.endedAt)
    }

    /** A heard write keeps the session it was given while that session exists. */
    @Test
    fun heardReturnsTheSameSessionWhileItExists() = runTest {
        arrange()
        val session = history.startSession(jazz.id, at(0)).id

        assertEquals(session, history.heard(session, at(60)))
    }

    /** Listens to [station] from [from] to [to] seconds, hearing [songs] a minute apart. */
    private suspend fun listen(
        station: Station,
        from: Long,
        to: Long,
        songs: List<String> = emptyList(),
    ): Long {
        val session = history.startSession(station.id, at(from)).id
        songs.forEachIndexed { index, text ->
            history.addTrack(session, at(from + 1 + 60L * index), song(text))
        }
        history.endSession(session, at(to))
        return session
    }

    /** Each favourite's last-played time, by station. */
    private suspend fun playedAt(): Map<String, Instant?> =
        favourites.favourites(FavouritesSort.YourOrder).first().associate {
            it.station.id to it.playedAt
        }

    private fun song(text: String): Song {
        val parts = text.split(" - ", limit = 2)
        return if (parts.size == 2) Song(text, parts[0], parts[1]) else Song(text, null, null)
    }

    /** [seconds] after [SampleData.NOW]. */
    private fun at(seconds: Long): Instant = SampleData.NOW.plus(Duration.ofSeconds(seconds))

    private companion object {
        /** A day, in seconds. */
        const val DAY = 24 * 60 * 60L
    }
}
