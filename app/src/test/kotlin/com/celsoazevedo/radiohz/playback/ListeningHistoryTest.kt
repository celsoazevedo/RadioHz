package com.celsoazevedo.radiohz.playback

import android.os.Looper
import androidx.media3.test.utils.FakeClock
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.FakeFavouriteRepository
import com.celsoazevedo.radiohz.data.FakeHistoryRepository
import com.celsoazevedo.radiohz.data.FakeStationRepository
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * docs/playback.md, the player interface: the player reports sound starting and stopping, sound
 * heard and songs to History, in order, each write with the session the one before returned; and
 * docs/data.md, play reports: one play reported for each listen the user starts, as it passes the
 * 30 seconds that keep its session, with History on or off; docs/data.md, history: a title becomes
 * a track only once it has stayed 60 seconds of the stream's sound, with the time its sound played.
 * The other history rules are History's, here the shared fake's.
 *
 * The stream plays as the clock's elapsed time moves, from [streamStartMs]: a title reported with
 * the song alone came into the stream where it plays then.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ListeningHistoryTest {
    private val stations = FakeStationRepository().apply { put(SampleData.harbourJazz) }
    private val history = FakeHistoryRepository(stations, FakeFavouriteRepository(stations))
    private val clock = SettableClock()
    private val station = SampleData.harbourJazz.id

    /** The clock's elapsed time at which the stream's time is 0, as at a new connection. */
    private var streamStartMs = 0L

    /** The History switch. */
    private val saving = MutableStateFlow(true)
    private val song = Song("Miles Davis - So What", "Miles Davis", "So What")

    @Test
    fun soundStartingBeginsASessionAndAfter30SecondsReportsOnePlay() = runTest {
        val listening = listening()

        listening.soundStarted(station, byUser = true)
        runCurrent()

        val session = history.sessions().asSnapshot().single()
        assertEquals(SampleData.NOW, session.startedAt)
        assertNull(session.endedAt)
        pass(29_999)
        assertEquals(emptyList<String>(), stations.reportedPlays)
        pass(1)
        assertEquals(listOf(station), stations.reportedPlays)

        repeat(3) {
            pass(DAY * 1000)
            listening.heard()
        }
        runCurrent()
        assertEquals("One listen, however long", listOf(station), stations.reportedPlays)
    }

    @Test
    fun soundStoppingEndsTheSession() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(10 * MINUTE)

        listening.soundStopped()
        runCurrent()

        assertEquals(
            SampleData.NOW.plusMillis(10 * MINUTE),
            history.sessions().asSnapshot().single().endedAt,
        )
    }

    /**
     * docs/data.md, history: with History off nothing is written, while plays are reported by the
     * same rule: none again within 5 minutes of the sound stopping on the station, one later.
     */
    @Test
    fun historyOffSavesNothingAndPlayReportsKeepTheirRule() = runTest {
        saving.value = false
        val listening = listening()

        listening.soundStarted(station, byUser = true)
        listening.song(song)
        clock.advanceTime(MINUTE)
        listening.heard()
        listening.soundStopped()
        clock.advanceTime(4 * MINUTE)
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(MINUTE)
        listening.soundStopped()
        runCurrent()
        assertEquals(listOf(station), stations.reportedPlays)
        clock.advanceTime(6 * MINUTE)
        listening.soundStarted(station, byUser = true)
        pass(30_000)

        assertEquals(emptyList<Any>(), history.sessions().asSnapshot())
        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        assertEquals(listOf(station, station), stations.reportedPlays)
    }

    /**
     * docs/data.md, history: switched off, the session in progress ends then and what is saved is
     * kept; switched on while sound plays, a new session starts then, with no play report.
     */
    @Test
    fun theSwitchEndsTheSessionInProgressAndStartsOneWhileSoundPlays() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(2 * MINUTE)

        saving.value = false
        runCurrent()
        clock.advanceTime(10 * MINUTE)
        listening.song(Song("Nina Simone - Feeling Good", "Nina Simone", "Feeling Good"))
        listening.heard()
        runCurrent()

        val ended = onlySession()
        assertEquals(SampleData.NOW.plusMillis(2 * MINUTE), ended.endedAt)
        assertEquals(listOf(song), history.tracks(null).asSnapshot().map { it.song })

        saving.value = true
        runCurrent()

        val sessions = history.sessions().asSnapshot()
        assertEquals(2, sessions.size)
        assertEquals(SampleData.NOW.plusMillis(12 * MINUTE), sessions.first().startedAt)
        assertNull(sessions.first().endedAt)
        assertEquals(listOf(station), stations.reportedPlays)
    }

    /** Play reports: none when the player started sound itself, after a reconnect or a call. */
    @Test
    fun soundThePlayerStartedReportsNoPlay() = runTest {
        val listening = listening()

        listening.soundStarted(station, byUser = false)
        pass(MINUTE)

        assertEquals(1, history.sessions().asSnapshot().size)
        assertEquals(emptyList<String>(), stations.reportedPlays)
    }

    /** Play reports: resuming within 5 minutes continues the session, which is one listen. */
    @Test
    fun resumingWithinFiveMinutesReportsNoSecondPlay() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(MINUTE)
        listening.soundStopped()
        clock.advanceTime(4 * MINUTE)

        listening.soundStarted(station, byUser = true)
        pass(MINUTE)

        assertEquals(1, history.sessions().asSnapshot().size)
        assertEquals(listOf(station), stations.reportedPlays)
    }

    @Test
    fun resumingLaterReportsAnotherPlay() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(MINUTE)
        listening.soundStopped()
        clock.advanceTime(6 * MINUTE)

        listening.soundStarted(station, byUser = true)
        pass(MINUTE)

        assertEquals(2, history.sessions().asSnapshot().size)
        assertEquals(listOf(station, station), stations.reportedPlays)
    }

    /**
     * Play reports: a listen under 30 seconds, whose session is dropped, is not reported, and
     * resuming, however soon, begins another, which is reported once it has lasted 30 seconds of
     * its own. The same with History off, where no session says so.
     */
    @Test
    fun aShortListenIsNotReportedAndTheNextIsCountedByItself() = runTest {
        for (historyOn in listOf(true, false)) {
            saving.value = historyOn
            val listening = listening()
            val before = stations.reportedPlays.size
            listening.soundStarted(station, byUser = true)
            pass(29_999)
            listening.soundStopped()
            pass(MINUTE)

            listening.soundStarted(station, byUser = true)
            pass(29_999)
            assertEquals("$historyOn", before, stations.reportedPlays.size)

            pass(1)
            assertEquals("$historyOn", before + 1, stations.reportedPlays.size)
            listening.soundStopped()
            pass(10 * MINUTE)
        }
    }

    /**
     * Play reports: a listen the user started that a dropped connection cuts short of 30 seconds is
     * still the user's when the player brings the sound back.
     */
    @Test
    fun aListenAReconnectBrokeInItsFirstSecondsIsReportedOnce() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        pass(20_000)
        listening.soundStopped()
        pass(2_000)

        listening.soundStarted(station, byUser = false)
        pass(29_999)
        assertEquals(emptyList<String>(), stations.reportedPlays)
        pass(1)
        listening.soundStopped()
        listening.soundStarted(station, byUser = false)
        pass(MINUTE)

        assertEquals(listOf(station), stations.reportedPlays)
    }

    /**
     * Play reports: History switched off, or on, in a listen's first 30 seconds changes neither
     * when its play is reported nor that it is once, whatever sessions History makes of it.
     */
    @Test
    fun switchingHistoryInTheFirstSecondsReportsTheListenOnce() = runTest {
        for (historyOn in listOf(true, false)) {
            saving.value = historyOn
            val listening = listening()
            val before = stations.reportedPlays.size
            listening.soundStarted(station, byUser = true)
            pass(10_000)
            saving.value = !historyOn
            pass(19_999)
            assertEquals("$historyOn", before, stations.reportedPlays.size)

            pass(1)
            assertEquals("$historyOn", before + 1, stations.reportedPlays.size)
            pass(MINUTE)
            listening.heard()
            pass(MINUTE)
            assertEquals("$historyOn", before + 1, stations.reportedPlays.size)
            listening.soundStopped()
            pass(10 * MINUTE)
        }
    }

    /** Play reports: a station left within 30 seconds is not reported, only the one heard on. */
    @Test
    fun onlyTheStationHeardLongEnoughIsReported() = runTest {
        val other = SampleData.meadowTalk.id
        stations.put(SampleData.meadowTalk)
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        pass(20_000)
        listening.soundStopped()

        listening.soundStarted(other, byUser = true)
        pass(MINUTE)

        assertEquals(listOf(other), stations.reportedPlays)
    }

    /** Play reports: with the timer late, as while the phone slept, sound stopping reports. */
    @Test
    fun aListenLongEnoughIsReportedAsItsSoundStops() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        runCurrent()
        clock.sleep(30_000)

        listening.soundStopped()
        runCurrent()

        assertEquals(listOf(station), stations.reportedPlays)
    }

    /**
     * Play reports: the 30 seconds are those History keeps the session by, on the same clock: set
     * back a little, both wait for it; set back past the start, both keep the listen.
     */
    @Test
    fun theClockSetBackHoldsAReportAsItHoldsTheSession() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        pass(10_000)
        clock.setBack(5_000)
        pass(20_000)
        assertEquals(emptyList<String>(), stations.reportedPlays)
        pass(5_000)
        assertEquals(listOf(station), stations.reportedPlays)
        listening.soundStopped()
        pass(10 * MINUTE)

        listening.soundStarted(station, byUser = true)
        pass(10_000)
        clock.setBack(60 * MINUTE)
        pass(20_000)

        assertEquals(listOf(station, station), stations.reportedPlays)
    }

    /**
     * Play reports: a stop recorded ahead of the clock, as before the clock was set back, is not
     * within the window, so starting the station again is another listen.
     */
    @Test
    fun aStopAheadOfTheClockContinuesNoListen() = runTest {
        val listening = listening()
        clock.advanceTime(DAY * 1000)
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(MINUTE)
        listening.soundStopped()
        clock.advanceTime(-DAY * 1000)

        listening.soundStarted(station, byUser = true)
        pass(MINUTE)

        assertEquals(2, history.sessions().asSnapshot().size)
        assertEquals(listOf(station, station), stations.reportedPlays)
    }

    /**
     * Play reports: after the process ends, returning to the station within the window continues
     * its session, and a session continued is not a new listen, so it is not reported again.
     */
    @Test
    fun aSessionContinuedAfterARestartReportsNoPlay() = runTest {
        listening().apply {
            soundStarted(station, byUser = true)
            clock.advanceTime(MINUTE)
            soundStopped()
        }
        runCurrent()
        clock.advanceTime(2 * MINUTE)

        listening().soundStarted(station, byUser = true)
        pass(MINUTE)

        assertEquals(1, history.sessions().asSnapshot().size)
        assertEquals(listOf(station), stations.reportedPlays)
    }

    /**
     * Play reports: with History on, a listen is what it makes one session of. Its sessions deleted
     * while paused, or replaced by an import, resuming starts a new one, which is reported.
     */
    @Test
    fun resumingAfterTheSessionWentReportsTheNewOne() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(MINUTE)
        listening.soundStopped()
        runCurrent()
        history.clearSessions()
        val imported = SampleData.NOW.minusSeconds(2 * DAY)
        history.put(
            Session(100, SampleData.harbourJazz, imported, imported.plusSeconds(3600), 0, false),
        )
        clock.advanceTime(MINUTE)

        listening.soundStarted(station, byUser = true)
        pass(MINUTE)

        assertEquals(2, history.sessions().asSnapshot().size)
        assertEquals(listOf(station, station), stations.reportedPlays)
    }

    /** History: a title that stays 60 seconds of sound becomes a track, with the time it played. */
    @Test
    fun aTitleThatStays60SecondsIsSavedWithTheTimeItCame() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(MINUTE)
        listening.song(song)

        pass(TITLE_HOLDS_MS - 1)
        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        assertFalse(onlySession().sentSongInfo)
        pass(1)

        val track = history.tracks(station).asSnapshot().single()
        assertEquals(song, track.song)
        assertEquals(SampleData.NOW.plusMillis(MINUTE), track.playedAt)
        assertEquals(1, onlySession().songCount)
    }

    /** History: a title that changes after 59 seconds is dropped as if it had not been sent. */
    @Test
    fun aTitleChangedAfter59SecondsIsDropped() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(Song("Harbour Jazz - the home of jazz", null, null))
        pass(59_000)

        listening.song(song)
        pass(TITLE_HOLDS_MS)

        val tracks = history.tracks(null).asSnapshot()
        assertEquals(listOf(song), tracks.map { it.song })
        assertEquals(listOf(SampleData.NOW.plusMillis(59_000)), tracks.map { it.playedAt })
    }

    /**
     * History: slogans that take turns every 5 to 20 seconds, as a station sends them in the song's
     * place, save nothing, and the session counts as one whose station sent no song information.
     */
    @Test
    fun slogansThatTakeTurnsSaveNothing() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)

        repeat(4) {
            for ((index, seconds) in listOf(5, 20, 12, 8, 17).withIndex()) {
                listening.song(Song("Harbour Jazz slogan $index", null, null))
                pass(seconds * 1_000L)
            }
        }
        listening.soundStopped()
        runCurrent()

        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        assertFalse(onlySession().sentSongInfo)
    }

    /** History: a block of adverts of 30 seconds each, then a song, saves only the song. */
    @Test
    fun advertsThenASongSaveOnlyTheSong() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        for (advert in listOf("Car advert", "Sofa advert", "Harbour Jazz jingle")) {
            listening.song(Song(advert, null, null))
            pass(30_000)
        }

        listening.song(song)
        pass(3 * MINUTE)

        val tracks = history.tracks(null).asSnapshot()
        assertEquals(listOf(song), tracks.map { it.song })
        assertEquals(listOf(SampleData.NOW.plusMillis(90_000)), tracks.map { it.playedAt })
    }

    /** History: sound stopping, as on Pause or Stop, drops the title that has not stayed yet. */
    @Test
    fun soundStoppingDropsTheTitleNotYetSaved() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        pass(MINUTE)
        listening.song(song)
        pass(30_000)

        listening.soundStopped()
        pass(10 * MINUTE)

        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        assertFalse(onlySession().sentSongInfo)
    }

    /**
     * History: a title saved before sound stops stays saved; in the session continued within 5
     * minutes the player reports it again, and History does not store it twice.
     */
    @Test
    fun aTitleSavedBeforeAPauseIsNotSavedAgainAfterIt() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(2 * MINUTE)
        listening.soundStopped()
        pass(2 * MINUTE)

        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(2 * MINUTE)

        assertEquals(1, history.sessions().asSnapshot().size)
        assertEquals(listOf(SampleData.NOW), history.tracks(null).asSnapshot().map { it.playedAt })
        assertEquals(1, onlySession().songCount)
    }

    /**
     * History: a song broken by a reconnect of 5 seconds after 40 seconds goes on counting when the
     * same song comes back on the new connection, whose stream times start again: 20 seconds more
     * save it, once, with the time its sound first played.
     */
    @Test
    fun aSongBrokenByAShortReconnectIsSavedOnceWithItsFirstTime() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(40_000)
        listening.soundStopped()
        pass(5_000)

        streamStartMs = clock.elapsedRealtime()
        listening.soundStarted(station, byUser = false)
        listening.song(song)
        pass(19_999)
        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        pass(1)
        pass(30_000)

        val track = history.tracks(null).asSnapshot().single()
        assertEquals(SampleData.NOW, track.playedAt)
        assertEquals(1, onlySession().songCount)
    }

    /**
     * History: a song broken for 5 seconds after 40 seconds within the same connection, as by a
     * rebuffer or a short call, goes on counting from where the sound stopped when the player
     * reports it again with the time it first came in: 20 seconds more of sound save it.
     */
    @Test
    fun aSongBrokenWithinTheConnectionCountsOnlyItsSound() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song, timeUs = 0)
        pass(40_000)
        listening.soundStopped()
        // The stream stands still while no sound plays.
        clock.advanceTime(5_000)
        streamStartMs += 5_000

        listening.soundStarted(station, byUser = false)
        listening.song(song, timeUs = 0)
        pass(19_999)
        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        pass(1)

        assertEquals(listOf(SampleData.NOW), history.tracks(null).asSnapshot().map { it.playedAt })
    }

    /**
     * History: a break longer than the continuation window is not joined: the song reported again
     * after it starts again, and is saved after 60 seconds more, with the time it came back.
     */
    @Test
    fun aSongBrokenBeyondTheWindowIsNotJoined() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(40_000)
        listening.soundStopped()
        pass(5 * MINUTE + 1)

        streamStartMs = clock.elapsedRealtime()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(30_000)
        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        pass(30_000)

        val track = history.tracks(null).asSnapshot().single()
        assertEquals(SampleData.NOW.plusMillis(40_000 + 5 * MINUTE + 1), track.playedAt)
    }

    /**
     * History: another song after a break drops the title waiting from before it, though their
     * sound together passes 60 seconds.
     */
    @Test
    fun anotherSongAfterABreakDropsTheTitleBeforeIt() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(40_000)
        listening.soundStopped()
        pass(5_000)

        listening.soundStarted(station, byUser = false)
        val next = Song("Nina Simone - Feeling Good", "Nina Simone", "Feeling Good")
        listening.song(next)
        pass(3 * MINUTE)

        assertEquals(listOf(next), history.tracks(null).asSnapshot().map { it.song })
    }

    /**
     * History: two titles delivered at once, as after the playback loop slept, are judged by their
     * own stream times: the first, which came 3 minutes before the second, is saved, with the time
     * its sound played.
     */
    @Test
    fun twoTitlesDeliveredTogetherAreJudgedByTheirStreamTimes() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        pass(MINUTE)
        val next = Song("Nina Simone - Feeling Good", "Nina Simone", "Feeling Good")
        clock.sleep(4 * MINUTE)

        listening.song(song, timeUs = MINUTE * 1000)
        listening.song(next, timeUs = 4 * MINUTE * 1000)
        runCurrent()

        val track = history.tracks(null).asSnapshot().single()
        assertEquals(song, track.song)
        assertEquals(SampleData.NOW.plusMillis(MINUTE), track.playedAt)
    }

    /**
     * History: a title whose 60 seconds of sound pass while the phone sleeps, and its timers with
     * it, is saved as the next title comes, with the time it played.
     */
    @Test
    fun aTitleThatStayedWhileThePhoneSleptIsSavedAsTheNextComes() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        runCurrent()

        clock.sleep(70_000)
        listening.song(Song("Harbour Jazz - the home of jazz", null, null))
        pass(0)

        val track = history.tracks(null).asSnapshot().single()
        assertEquals(song, track.song)
        assertEquals(SampleData.NOW, track.playedAt)
    }

    /**
     * History: a title whose 60 seconds of sound pass while the phone sleeps is saved as the sound
     * stops, with the time it played.
     */
    @Test
    fun aTitleThatStayedWhileThePhoneSleptIsSavedAsSoundStops() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        runCurrent()

        clock.sleep(70_000)
        listening.soundStopped()
        pass(0)

        assertEquals(listOf(SampleData.NOW), history.tracks(null).asSnapshot().map { it.playedAt })
    }

    /**
     * History: slogans that change within 60 seconds of stream time are dropped also when delivered
     * at once, and the song after them is saved with the time its sound played.
     */
    @Test
    fun slogansDeliveredTogetherAreStillDropped() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        clock.sleep(3 * MINUTE)

        listening.song(Song("Harbour Jazz slogan 1", null, null), timeUs = 0)
        listening.song(Song("Harbour Jazz slogan 2", null, null), timeUs = 30_000_000)
        listening.song(song, timeUs = 50_000_000)
        pass(1_000)

        val track = history.tracks(null).asSnapshot().single()
        assertEquals(song, track.song)
        assertEquals(SampleData.NOW.plusMillis(50_000), track.playedAt)
    }

    /**
     * History: sound starting on another station drops the title of the one before that has not
     * stayed yet, also with no stop between, and the new station's title is its own.
     */
    @Test
    fun anotherStationDropsTheTitleNotYetSaved() = runTest {
        val other = SampleData.meadowTalk.also { stations.put(it) }.id
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(40_000)

        listening.soundStarted(other, byUser = true)
        val news = Song("Morning news", null, null)
        listening.song(news)
        pass(TITLE_HOLDS_MS)

        assertEquals(emptyList<Any>(), history.tracks(station).asSnapshot())
        assertEquals(listOf(news), history.tracks(other).asSnapshot().map { it.song })
    }

    /**
     * History: the 60 seconds are counted in the stream's time, not by the time of day, so a clock
     * set back an hour while the title plays saves it after 60 seconds, at the time it played.
     */
    @Test
    fun aClockSetBackNeitherShortensNorLengthensTheWait() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        pass(MINUTE)
        listening.song(song)
        pass(30_000)

        clock.setBack(60 * MINUTE)
        pass(29_999)
        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
        pass(1)

        val track = history.tracks(null).asSnapshot().single()
        assertEquals(SampleData.NOW.plusMillis(MINUTE), track.playedAt)
    }

    /**
     * History: the History switch turned off and on again while a title plays drops it, since a
     * title that came before the new session is not its song.
     */
    @Test
    fun theSwitchChangingDropsTheTitleNotYetSaved() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        listening.song(song)
        pass(20_000)
        saving.value = false
        runCurrent()
        pass(20_000)
        saving.value = true
        runCurrent()

        pass(10 * MINUTE)

        assertEquals(emptyList<Any>(), history.tracks(null).asSnapshot())
    }

    /**
     * History: a title not yet saved when its session goes, as when an import replaces the history,
     * is saved once it has stayed, in a new session started at the time the title came, without a
     * play report.
     */
    @Test
    fun aTitleWhoseSessionWentIsSavedInANewSession() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        runCurrent()
        val first = onlySession().id
        pass(MINUTE)
        listening.song(song)
        pass(30_000)

        history.endSession(first, SampleData.NOW.plusSeconds(1))
        pass(30_000)

        val session = onlySession()
        assertNotEquals(first, session.id)
        assertEquals(SampleData.NOW.plusMillis(MINUTE), session.startedAt)
        assertEquals(1, session.songCount)
        assertEquals(listOf(station), stations.reportedPlays)
    }

    /**
     * History: a write for a session that no longer exists starts a new one, without a play report,
     * and the writes after it use the new session.
     */
    @Test
    fun laterWritesUseTheSessionHistoryReturned() = runTest {
        val listening = listening()
        listening.soundStarted(station, byUser = true)
        runCurrent()
        val first = history.sessions().asSnapshot().single().id
        history.endSession(first, SampleData.NOW.plusSeconds(1))
        clock.advanceTime(MINUTE)

        listening.heard()
        clock.advanceTime(MINUTE)
        listening.song(song)
        pass(MINUTE)
        listening.soundStopped()
        runCurrent()

        val session = history.sessions().asSnapshot().single()
        assertEquals(SampleData.NOW.plusMillis(MINUTE), session.startedAt)
        assertEquals(SampleData.NOW.plusMillis(3 * MINUTE), session.endedAt)
        assertEquals(1, session.songCount)
        assertEquals(listOf(station), stations.reportedPlays)
    }

    @Test
    fun nothingIsWrittenWithoutASession() = runTest {
        val listening = listening()

        listening.heard()
        listening.song(song)
        listening.soundStopped()
        runCurrent()

        assertEquals(0, history.sessions().asSnapshot().size)
        assertEquals(0, history.tracks(null).asSnapshot().size)
    }

    /**
     * Playback goes on whatever happens to History: a write that fails keeps the session, and the
     * next writes go to it.
     */
    @Test
    fun aFailedWriteKeepsTheSession() = runTest {
        var failHeard = true
        val failing =
            object : HistoryRepository by history {
                override suspend fun heard(sessionId: Long, at: Instant): Long {
                    if (failHeard) {
                        failHeard = false
                        throw IllegalStateException("The database is busy")
                    }
                    return history.heard(sessionId, at)
                }
            }
        val listening =
            ListeningHistory(failing, stations, saving, ::positionUs, clock, backgroundScope)
        listening.soundStarted(station, byUser = true)
        clock.advanceTime(MINUTE)
        listening.heard()
        clock.advanceTime(MINUTE)

        listening.song(song)
        pass(MINUTE)
        listening.soundStopped()
        runCurrent()

        val session = onlySession()
        assertEquals(1, session.songCount)
        assertEquals(SampleData.NOW.plusMillis(3 * MINUTE), session.endedAt)
    }

    /** Playback goes on whatever happens to History: a failed write does not stop the next ones. */
    @Test
    fun aFailedWriteDoesNotStopTheNextOnes() = runTest {
        val listening = listening()

        listening.soundStarted("0a1b2c3d-0000-4000-8000-00000000dead", byUser = true)
        listening.soundStarted(station, byUser = true)
        runCurrent()

        assertEquals(
            Instant.ofEpochMilli(clock.currentTimeMillis()),
            history.sessions().asSnapshot().single().startedAt,
        )
    }

    private suspend fun onlySession() = history.sessions().asSnapshot().single()

    /**
     * Makes the writes sent so far, as the app does at once, then moves the clock on by [ms] and
     * runs the timers that fall due and the writes they send, until none is left.
     */
    private fun TestScope.pass(ms: Long) {
        runCurrent()
        clock.advanceTime(ms)
        val main = shadowOf(Looper.getMainLooper())
        do {
            main.idle()
            runCurrent()
        } while (!main.isIdle)
    }

    private fun TestScope.listening() =
        ListeningHistory(history, stations, saving, ::positionUs, clock, backgroundScope)

    /** Where the stream plays now. */
    private fun positionUs() = (clock.elapsedRealtime() - streamStartMs) * 1000

    /** [song] came into the stream where it plays now. */
    private fun ListeningHistory.song(song: Song) = song(song, positionUs())

    private companion object {
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * 60L
    }
}

/**
 * Media3's fake clock, not moving by itself, whose time of day can be set back alone, and on which
 * the phone can [sleep]: the elapsed real time and the time of day move on, while the uptime, on
 * which the handler's delays count, stands still.
 */
private class SettableClock :
    FakeClock(SampleData.NOW.toEpochMilli(), 0, /* isAutoAdvancing= */ false) {
    private var setBackMs = 0L
    private var sleptMs = 0L

    @Synchronized
    fun setBack(ms: Long) {
        setBackMs += ms
    }

    @Synchronized
    fun sleep(ms: Long) {
        sleptMs += ms
    }

    @Synchronized
    override fun currentTimeMillis(): Long = super.currentTimeMillis() - setBackMs + sleptMs

    @Synchronized override fun elapsedRealtime(): Long = super.elapsedRealtime() + sleptMs

    @Synchronized override fun uptimeMillis(): Long = super.elapsedRealtime()
}
