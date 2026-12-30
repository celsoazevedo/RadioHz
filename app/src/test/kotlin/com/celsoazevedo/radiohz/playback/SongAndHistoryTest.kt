package com.celsoazevedo.radiohz.playback

import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.testing.SampleData
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The real player's song information and history writes, from a local server sending ICY metadata,
 * or ID3 in HLS: docs/playback.md, the player interface and song information; docs/data.md, history
 * and play reports.
 */
@RunWith(AndroidJUnit4::class)
class SongAndHistoryTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val live = repeated(fixture("lc.aac"), 20)
    private val station = rig.station("/live.aac")

    @After fun tearDown() = rig.close()

    /**
     * The song is not known yet until song information arrives, so "No song info" never flashes.
     */
    @Test
    fun theSongIsNotKnownUntilSongInformationArrives() {
        serve(withIcy(live, listOf(null, null, null, "Miles Davis - So What")))

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        assertEquals(SongState.NotKnownYet, player.state.value.song)

        rig.runUntil { player.state.value.song is SongState.Known }
        assertEquals(
            SongState.Known(Song("Miles Davis - So What", "Miles Davis", "So What")),
            player.state.value.song,
        )
    }

    /**
     * docs/quality.md, untrusted data: an ICY block of the largest size, made to make a
     * backtracking pattern slow, does not hold up the player; the song in the next block arrives.
     */
    @Test
    fun aHostileIcyBlockDoesNotHoldUpThePlayer() {
        val hostile = "a='".repeat(MAX_ICY_BYTES / 3).toByteArray()
        serve(
            withIcyBlocks(
                live,
                listOf(hostile, "StreamTitle='Miles Davis - So What';".toByteArray()),
            ),
        )

        player.playStation(station.id)

        rig.runUntil { player.state.value.song is SongState.Known }
        assertEquals(
            "Miles Davis - So What",
            (player.state.value.song as SongState.Known).song.text,
        )
    }

    /** Song information: ID3's artist and title in HLS, here at the start of packed audio. */
    @Test
    fun hlsSongInformationArrives() {
        val hls = rig.station("/hls/index.m3u8", hls = true)
        rig.server.answer(
            "/hls/index.m3u8",
            text(String(fixture("hls-packed/index.m3u8")), "application/vnd.apple.mpegurl"),
        )
        for (index in 0..3) {
            val segment = fixture("hls-packed/seg$index.aac")
            val sent = if (index == 0) withId3Song(segment, "Miles Davis", "So What") else segment
            rig.server.answer("/hls/seg$index.aac", audio(sent))
        }

        player.playStation(hls.id)

        rig.runUntil { player.state.value.song is SongState.Known }
        assertEquals(
            SongState.Known(Song("Miles Davis - So What", "Miles Davis", "So What")),
            player.state.value.song,
        )
    }

    /**
     * docs/playback.md, song information: the time Media3 gives ID3 in HLS is the stream's time
     * that the player's position gives History: as the song in the third segment, 2 seconds in,
     * arrives, the position has reached it, by less than a second.
     */
    @Test
    fun hlsSongTimesAreTheStreamPositionsTime() {
        val hls = rig.station("/hls/index.m3u8", hls = true)
        rig.server.answer(
            "/hls/index.m3u8",
            text(String(fixture("hls-packed/index.m3u8")), "application/vnd.apple.mpegurl"),
        )
        for (index in 0..3) {
            val segment = fixture("hls-packed/seg$index.aac")
            val sent = if (index == 2) withId3Song(segment, "Miles Davis", "So What") else segment
            rig.server.answer("/hls/seg$index.aac", audio(sent))
        }
        var times: Pair<Long, Long>? = null
        rig.exo.addListener(
            object : Player.Listener {
                override fun onMetadata(metadata: Metadata) {
                    if (songText(metadata) != null) {
                        times = metadata.presentationTimeUs to rig.exo.streamPositionUs()
                    }
                }
            },
        )

        player.playStation(hls.id)

        rig.runUntil { times != null }
        val (timeUs, positionUs) = checkNotNull(times)
        assertTrue("$timeUs", timeUs in 1_900_000..2_100_000)
        assertTrue("$positionUs", positionUs - timeUs in 0 until 1_000_000)
    }

    /**
     * Song information: the song in the XML document a station's playout system sends in its place,
     * here in its ID3 title in HLS, saved from a real stream, shows as the song, never the XML.
     */
    @Test
    fun theSongInAnXmlDocumentInHlsIsTheSong() {
        val hls = rig.station("/hls/index.m3u8", hls = true)
        rig.server.answer(
            "/hls/index.m3u8",
            text(String(fixture("hls-packed/index.m3u8")), "application/vnd.apple.mpegurl"),
        )
        for (index in 0..3) {
            val segment = fixture("hls-packed/seg$index.aac")
            val sent =
                if (index == 0) withId3Frames(segment, sample("xml-id3-frames.bin")) else segment
            rig.server.answer("/hls/seg$index.aac", audio(sent))
        }

        player.playStation(hls.id)

        assertTheSongArrives(Song("Snow Patrol - Chasing Cars", "Snow Patrol", "Chasing Cars"))
    }

    /** As [theSongInAnXmlDocumentInHlsIsTheSong], from an ICY block saved from a real stream. */
    @Test
    fun theSongInAnXmlDocumentInIcyIsTheSong() {
        serve(withIcyBlocks(live, listOf(sample("xml-icy-block.bin"))))

        player.playStation(station.id)

        assertTheSongArrives(
            Song(
                "Black Eyed Peas - I Gotta Feeling (Fmif Remix Edit)",
                "Black Eyed Peas",
                "I Gotta Feeling (Fmif Remix Edit)",
            ),
        )
    }

    /** Song information: a station that sends none says so, after 10 seconds of sound. */
    @Test
    fun aStationThatSendsNoSongInformationSaysSo() {
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.passTime(9_999)
        assertEquals(SongState.NotKnownYet, player.state.value.song)
        rig.passTime(1)

        assertEquals(SongState.None, player.state.value.song)
    }

    @Test
    fun emptySongInformationMeansNone() {
        serve(withIcy(live, listOf("")))

        player.playStation(station.id)

        rig.runUntil { player.state.value.song == SongState.None }
    }

    /** Stations send empty titles between songs: the last song stays. */
    @Test
    fun emptySongInformationAfterASongKeepsTheSong() {
        serve(withIcy(live, listOf("Miles Davis - So What", "", "")))
        player.playStation(station.id)
        rig.runUntil { player.state.value.song is SongState.Known }

        rig.runUntil { rig.exo.currentPosition > 2_000 }

        assertEquals(
            "Miles Davis - So What",
            (player.state.value.song as SongState.Known).song.text,
        )
    }

    /**
     * What is not a song, though it has text, counts as empty song information: from the start the
     * station sends none, and no text but a song's ever shows.
     */
    @Test
    fun whatIsNotASongMeansNone() {
        serve(withIcy(live, listOf(" - ", IDENT, "AD 4", "Unknown")))
        val seen = mutableSetOf<SongState>()

        player.playStation(station.id)
        rig.runUntil {
            seen += player.state.value.song
            rig.exo.currentPosition > 2_000
        }

        assertEquals(setOf(SongState.NotKnownYet, SongState.None), seen)
    }

    /**
     * After a song, what is not one keeps the song and its picture, as empty song information does,
     * until the next song. An address beside it is still the picture's.
     */
    @Test
    fun whatIsNotASongKeepsTheSongAndItsPicture() {
        rig.songArtwork(true)
        val next = piece("B - Two", null)
        val pieces =
            listOf(piece("A - One", picture(1))) +
                listOf(" - ", IDENT, "AD 4", "STOP ADBREAK 3", "Unknown").map { piece(it, "") } +
                piece("AD 5", picture(2)) +
                next
        rig.server.answer(
            "/live.aac",
            audio(withIcyBlocks(live, pieces), "audio/aac", "icy-metaint" to "$ICY_INTERVAL"),
        )
        val seen = mutableListOf<Pair<SongState, String?>>()

        player.playStation(station.id)
        rig.runUntil {
            val now = player.state.value.let { it.song to it.songArtwork }
            if (seen.lastOrNull() != now) seen += now
            now.first == SongState.Known(Song("B - Two", "B", "Two"))
        }

        val one = SongState.Known(Song("A - One", "A", "One"))
        assertEquals(listOf(one to picture(1), one to picture(2)), seen.drop(1).dropLast(1))
        assertEquals(null, seen.last().second)
    }

    /** Song information: each connection starts again from not known yet. */
    @Test
    fun aNewConnectionDoesNotKnowTheSongYet() {
        serve(withIcy(live, listOf("Miles Davis - So What")))
        player.playStation(station.id)
        rig.runUntil { player.state.value.song is SongState.Known }

        player.pause()
        player.play()
        // Play reads the station's row again before it connects.
        rig.runUntilStatus(PlayerStatus.Connecting)

        assertEquals(SongState.NotKnownYet, player.state.value.song)
    }

    /** History: sound starting begins a session, whose play is reported; Pause ends it. */
    @Test
    fun soundStartingAndStoppingAreReportedToHistory() {
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { rig.historyWrites == listOf("start") }
        assertEquals(emptyList<String>(), rig.stations.reportedPlays)
        rig.passTime(30_000)

        player.pause()

        rig.runUntil { rig.historyWrites == listOf("start", "end") }
        assertEquals(listOf(station.id), rig.stations.reportedPlays)
    }

    /** The player interface: History hears about once a minute while sound plays. */
    @Test
    fun historyHearsAboutOnceAMinute() {
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.passTime(HEARD_EVERY_MS - 1)
        rig.runUntil { rig.historyWrites == listOf("start") }
        rig.passTime(1)
        rig.runUntil { rig.historyWrites == listOf("start", "heard") }
        rig.passTime(HEARD_EVERY_MS)
        rig.runUntil { rig.historyWrites == listOf("start", "heard", "heard") }
    }

    /**
     * docs/data.md, history: a title goes to History once it has stayed 60 seconds of the stream's
     * sound, and one that changed sooner never does. The stream's titles all come within its first
     * second and it plays for 68.7 seconds, while the player's timers stand still: the title is
     * judged by the stream's times as the sound stops at its end, and saved with the time it
     * played.
     */
    @Test
    fun aTitleGoesToHistoryOnceItHasStayed60SecondsOfTheStream() {
        val titles = listOf("A - One", null, "A - One", "B - Two", "B - Two")
        serve(withIcy(live, titles))

        player.playStation(station.id)

        rig.runUntil { "end" in rig.historyWrites }
        assertEquals(listOf("start", "track B - Two", "end"), rig.historyWrites)
        assertTheTrackCameAtTheStart()
    }

    /**
     * docs/data.md, history: a title whose stream ends before it has stayed 60 seconds is not
     * saved, and goes on counting when the same song comes back on the next connection within the
     * continuation window, whose times start again: saved once, with the time it first came.
     */
    @Test
    fun aSongBrokenByAReconnectGoesOnCounting() {
        serve(withIcy(repeated(fixture("lc.aac"), 15), listOf("Miles Davis - So What")))
        player.playStation(station.id)
        rig.runUntilStopped(1)
        assertEquals(listOf("start", "end"), rig.historyWrites)

        rig.passTime(FIRST_WAIT_MS)

        rig.runUntil { rig.historyWrites.count { it == "end" } == 2 }
        assertEquals(
            listOf("start", "end", "start", "track Miles Davis - So What", "end"),
            rig.historyWrites,
        )
        assertTheTrackCameAtTheStart()
    }

    /**
     * docs/data.md, history: Pause before a title has stayed 60 seconds drops it. The stream plays
     * for 51.5 seconds, as fast as Media3 plays it here, so the title cannot stay however far it
     * has played; if it has played to its end, Pause stops the player waiting to reconnect.
     */
    @Test
    fun pauseBeforeATitleHasStayedDropsIt() {
        serve(withIcy(repeated(fixture("lc.aac"), 15), listOf("Miles Davis - So What")))
        player.playStation(station.id)
        rig.runUntil { player.state.value.song is SongState.Known }
        rig.runUntil { "start" in rig.historyWrites }

        player.pause()
        rig.runUntil { rig.historyWrites == listOf("start", "end") }
        rig.passTime(TITLE_HOLDS_MS)

        assertEquals(listOf("start", "end"), rig.historyWrites)
    }

    /**
     * docs/data.md, history: the station's own part goes before the song is shown, and the song
     * goes to History without it.
     */
    @Test
    fun theStationsOwnPartIsNotTheSong() {
        val titles =
            listOf(
                "Miles Davis - So What - Harbour Jazz",
                "Miles Davis - So What",
                "Bill Evans - Peace Piece - Harbour Jazz",
            )
        serve(withIcy(live, titles))

        player.playStation(station.id)

        rig.runUntil { (player.state.value.song as? SongState.Known)?.song?.artist == "Bill Evans" }
        assertEquals(
            SongState.Known(Song("Bill Evans - Peace Piece", "Bill Evans", "Peace Piece")),
            player.state.value.song,
        )
        rig.runUntil { "end" in rig.historyWrites }
        assertEquals(listOf("start", "track Bill Evans - Peace Piece", "end"), rig.historyWrites)
    }

    /**
     * docs/data.md, station edits: the stream sends its source's name and website, so those are the
     * station's own part of the song information, not the user's name and website for it.
     */
    @Test
    fun theStationsOwnPartIsItsSourcesAfterAnEdit() {
        rig.stations.put(station.copy(homepage = "https://harbourjazz.example/"))
        rig.stationEdits.put(
            StationEdit(station.id, name = "My Jazz", homepage = "https://my-jazz.example/"),
        )
        val titles =
            listOf("Harbour Jazz - Miles Davis - So What", "Peace Piece - harbourjazz.example")
        serve(withIcy(live, titles))

        player.playStation(station.id)

        rig.runUntil { player.state.value.song is SongState.Known }
        val first = player.state.value.song
        assertEquals(
            SongState.Known(Song("Miles Davis - So What", "Miles Davis", "So What")),
            first,
        )
        rig.runUntil { player.state.value.song != first }
        assertEquals(SongState.Known(Song("Peace Piece", null, null)), player.state.value.song)
        assertEquals("My Jazz", (player.state.value.item as PlayerItem.LiveStation).station.name)
    }

    /** Play reports: a reconnect is no play of its own, and the listen it goes on with is one. */
    @Test
    fun aReconnectReportsNoPlayOfItsOwn() {
        rig.server.answer("/live.aac") { audio(repeated(fixture("lc.aac"), 2)) }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)

        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.runUntil { rig.historyWrites == listOf("start", "end", "start") }
        rig.passTime(30_000)
        assertEquals(listOf(station.id), rig.stations.reportedPlays)
    }

    /** Play reports: an alarm's start counts as the user's, who chose its station. */
    @Test
    fun aStationAnAlarmStartsIsReported() {
        rig.server.answer("/live.aac", audio(live))
        rig.player.ringOnAlarmStream(true)
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { rig.historyWrites == listOf("start") }

        rig.passTime(30_000)

        assertEquals(listOf(station.id), rig.stations.reportedPlays)
    }

    /** Play reports: resuming within 5 minutes continues the session, so no second report. */
    @Test
    fun resumingSoonSendsNoSecondPlayReport() {
        rig.server.answer("/live.aac", audio(live))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(60_000)
        player.pause()
        rig.passTime(4 * 60_000)

        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.runUntil { rig.historyWrites.count { it == "start" } == 2 }
        assertEquals(listOf(station.id), rig.stations.reportedPlays)
    }

    @Test
    fun aStationThatFailsSendsNoPlayReport() {
        rig.server.answer("/live.aac", MockResponse.Builder().code(503).build())

        player.playStation(station.id)
        rig.runUntilStopped(1)

        assertEquals(emptyList<String>(), rig.stations.reportedPlays)
        assertEquals(emptyList<String>(), rig.historyWrites)
    }

    /**
     * The one track written came at the stream's start, when the player's timers had not moved:
     * [SampleData.NOW], less the moment the song information took to reach the player.
     */
    private fun assertTheTrackCameAtTheStart() {
        val time = rig.trackTimes.single()
        assertTrue("$time", time in SampleData.NOW.minusSeconds(1)..SampleData.NOW)
    }

    private fun serve(stream: ByteArray) {
        rig.server.answer("/live.aac", audio(stream, "audio/aac", "icy-metaint" to "$ICY_INTERVAL"))
    }

    /**
     * Every song state on the way to [song] is the song or not known yet, never the XML. The player
     * reports to History only the songs it shows, so the XML never reaches Tracks either. Whether
     * the song does is for the tests above: these streams do not play for the 60 seconds it takes.
     */
    private fun assertTheSongArrives(song: Song) {
        val known = SongState.Known(song)
        val seen = mutableSetOf<SongState>()
        rig.runUntil {
            seen += player.state.value.song
            player.state.value.song == known
        }

        assertEquals(setOf(SongState.NotKnownYet, known), seen)
    }

    /** The bytes of a sample in `app/src/test/resources/stream-metadata/`. */
    private fun sample(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/stream-metadata/$name")) { "No sample $name" }
            .use { it.readBytes() }
}

/** An iHeart station's own name in the song's place, with fields as it sends them. */
private const val IDENT = "LA's #1 Hit Music Station - text=\"102.7 KIIS FM\" song_spot=\"T\""

/** The longest ICY block: its length byte counts 16 bytes, at most 255 times. */
private const val MAX_ICY_BYTES = 255 * 16

/**
 * [segment], packed audio that starts with an ID3 v2.4 tag, with [artist] (`TPE1`) and [title]
 * (`TIT2`) added to the tag.
 */
private fun withId3Song(segment: ByteArray, artist: String, title: String): ByteArray =
    withId3Frames(segment, id3Text("TPE1", artist) + id3Text("TIT2", title))

/** [segment], packed audio that starts with an ID3 v2.4 tag, with [added] frames after its own. */
private fun withId3Frames(segment: ByteArray, added: ByteArray): ByteArray {
    val size = (6..9).fold(0) { total, index -> total shl 7 or segment[index].toInt() }
    val frames = segment.copyOfRange(ID3_HEADER, ID3_HEADER + size) + added
    return segment.copyOf(6) +
        synchsafe(frames.size) +
        frames +
        segment.copyOfRange(ID3_HEADER + size, segment.size)
}

/** An ID3 v2.4 text frame [id] holding [text] in UTF-8. */
internal fun id3Text(id: String, text: String): ByteArray {
    val data = byteArrayOf(3) + text.toByteArray()
    return id.toByteArray() + synchsafe(data.size) + byteArrayOf(0, 0) + data
}

/** [value] as ID3 writes sizes: four bytes of seven bits each. */
internal fun synchsafe(value: Int) = ByteArray(4) { ((value shr (7 * (3 - it))) and 0x7F).toByte() }

/** The length of an ID3 tag's header, before its frames. */
private const val ID3_HEADER = 10
