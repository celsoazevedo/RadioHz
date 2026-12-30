package com.celsoazevedo.radiohz.playback

import android.net.Uri
import android.util.Log
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.playback.recording.decode
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.fixture
import com.celsoazevedo.radiohz.testing.liveStream
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeoutException
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import okio.BufferedSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/quality.md, untrusted data, through the real app on a phone, with the phone's own decoders
 * and encoders: whatever a station's server sends, the app neither ends nor hangs, while listening,
 * while recording, copied or converted, and while the station form tries an address. A stream with
 * no audio is a failed connection, tried again; broken audio plays as far as the decoders can, or
 * fails and is tried again; a recording of it is kept whole and plays, or goes with its row; and
 * the form says an address that gives no audio does not play. The app's process is the test's, so
 * an escape would end the run. The JVM's Hostile*Test classes hold the cases in full.
 */
@RunWith(AndroidJUnit4::class)
class HostileStreamsDeviceTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val mp3 = fixture("mp3-44k.mp3")
    private val aac = fixture("lc.aac")

    /** What is not audio: each is tried again, and the player stays connecting. */
    @Test
    fun whatIsNotAudioNeverPlays() {
        val cases =
            listOf<(RecordedRequest) -> MockResponse>(
                { answer(noise(64 * 1024), "audio/mpeg") },
                { answer(WEB_PAGE, "audio/mpeg") },
                { MockResponse.Builder().code(204).build() },
                { MockResponse.Builder().code(404).body(Buffer().write(WEB_PAGE)).build() },
                { endlessError() },
                { answer(gzipBomb(64 * 1024 * 1024), "audio/mpeg", "Content-Encoding" to "gzip") },
            )
        app.openApp()
        cases.forEachIndexed { i, case ->
            val station = station(i + 1, case)
            app.play(station)
            app.waitFor("case ${i + 1} tried again", seconds = 30) { requests(i + 1) >= 2 }

            assertEquals("Case ${i + 1}", PlayerStatus.Connecting, app.status())
        }
    }

    /**
     * Broken audio, sent live: the phone's decoders play what they can of it, and the player never
     * shows the error while it keeps trying. Each case's statuses are logged under `HOSTILE`.
     */
    @Test
    fun brokenAudioIsPlayedOrTriedAgain() {
        val cases =
            listOf(
                Broken("MP3 then noise", mp3 + noise(16 * 1024), "audio/mpeg", 32_000),
                Broken("MP3 frames cut short", cutShort(repeated(mp3, 2)), "audio/mpeg", 32_000),
                Broken("MP3 at two rates", mp3 + fixture("mp3-22k.mp3"), "audio/mpeg", 32_000),
                Broken("damaged ADTS headers", damagedAdts(repeated(aac, 2)), "audio/aac", 24_000),
                Broken("AAC of two kinds", aac + fixture("hev2.aac"), "audio/aac", 24_000),
                Broken("Ogg with bad CRCs", badOggCrcs(fixture("opus.ogg")), "audio/ogg", 16_000),
                Broken("Ogg of mixed codecs", mixedOgg(), "audio/ogg", 24_000),
                Broken("damaged FLAC", damagedFlac(fixture("flac.flac")), "audio/flac", 40_000),
            )
        app.openApp()
        cases.forEachIndexed { i, case ->
            val station = station(i + 1) { liveStream(it, case.bytes, case.rate, case.type) }
            app.play(station)
            app.waitFor("${case.name} loaded") { loaded(station) }
            val seen = mutableSetOf<PlayerStatus>()
            app.holdsFor("${case.name}: no error", seconds = 8) {
                seen += app.status()
                app.status() != PlayerStatus.Error
            }
            Log.i(TAG, "${case.name}: $seen")
        }
    }

    /** A stream that ends after 3 seconds: tried again at once, and plays again. */
    @Test
    fun aStreamThatEndsSoonComesBack() {
        val station = station(1) { answer(aac, "audio/aac") }
        app.openApp()
        app.play(station)

        app.waitFor("sound") { app.status() == PlayerStatus.Playing }
        app.waitFor("a second connection") { requests(1) >= 2 }
        app.waitFor("sound again") { app.status() == PlayerStatus.Playing }
    }

    /**
     * Song information as a hostile station sends it: control and direction characters, a title of
     * the largest block, and text that is not UTF-8, each cleaned and capped before it shows.
     */
    @Test
    fun hostileSongInformationIsCleaned() {
        val titles =
            listOf(
                "\u0000Miles\u0007 Davis\u202E - \u2066So\u0008 What\u200B" to
                    "Miles Davis - So What",
                "A".repeat(4000) to "A".repeat(500),
            )
        app.openApp()
        titles.forEachIndexed { i, (sent, shown) ->
            val station =
                station(i + 1) { liveStream(it, aac, LC_BYTES_PER_SECOND, title = { sent }) }
            app.play(station)

            app.waitFor("the song") {
                (app.player.state.value.song as? SongState.Known)?.song?.text == shown
            }
        }
    }

    /** Broken audio recorded as Automatic copies it: the file is whole and plays, or goes. */
    @Test fun brokenAudioRecordedAsItIs() = assertRecordings(RecordingConversion.Automatic)

    /** Broken audio converted by the phone's own decoder and encoder. */
    @Test fun brokenAudioConverted() = assertRecordings(RecordingConversion.AlwaysConvert)

    /** The station form: an address with no audio does not play; broken audio does. */
    @Test
    fun theStationFormTriesHostileAddresses() {
        app.streams.answer("/noise") { answer(noise(64 * 1024), "audio/mpeg") }
        app.streams.answer("/error") { endlessError() }
        app.streams.answer("/damaged") { answer(damagedAdts(repeated(aac, 2)), "audio/aac") }
        app.openApp()

        assertTrue("Noise does not play", tryInTheForm("/noise"))
        assertTrue("An endless error does not play", tryInTheForm("/error"))
        assertFalse("Damaged ADTS plays", tryInTheForm("/damaged"))
    }

    /**
     * Records each broken case for 5 seconds of audio with [conversion], then stops; the recording
     * ends with Stop or with `RecordingInterrupted`, and its file, if kept, plays in the app. One
     * that changes its format goes on converted under Automatic, and says so (docs/playback.md,
     * messages). What Android's own decoder makes of it is logged under `HOSTILE`.
     */
    private fun assertRecordings(conversion: RecordingConversion) {
        runBlocking { app.graph.settings.update { it.copy(recordingConversion = conversion) } }
        val cases =
            listOf(
                Broken("MP3 then noise", mp3 + noise(16 * 1024), "audio/mpeg", 32_000),
                Broken("MP3 frames cut short", cutShort(repeated(mp3, 2)), "audio/mpeg", 32_000),
                Broken(
                    "MP3 at two rates",
                    mp3 + fixture("mp3-22k.mp3"),
                    "audio/mpeg",
                    32_000,
                    changesFormat = true,
                ),
                Broken("damaged ADTS headers", damagedAdts(repeated(aac, 2)), "audio/aac", 24_000),
                Broken(
                    "AAC of two kinds",
                    aac + fixture("hev2.aac"),
                    "audio/aac",
                    24_000,
                    changesFormat = true,
                ),
                Broken("Ogg with bad CRCs", badOggCrcs(fixture("opus.ogg")), "audio/ogg", 16_000),
                Broken(
                    "Ogg of mixed codecs",
                    mixedOgg(),
                    "audio/ogg",
                    24_000,
                    changesFormat = true,
                ),
                Broken("damaged FLAC", damagedFlac(fixture("flac.flac")), "audio/flac", 40_000),
            )
        app.openApp()
        // The player is built on the main thread, as the app builds it: Google's Cast library
        // refuses any other.
        val player = app.onMain { app.player }
        runBlocking { player.convertedFormats() }
        cases.forEachIndexed { i, case ->
            val station = station(i + 1) { liveStream(it, case.bytes, case.rate, case.type) }
            val before = recordings().size
            app.play(station)
            app.waitFor("${case.name}: Record", seconds = 30) {
                loaded(station) && app.player.state.value.recording == RecordingState.Available
            }
            app.onMain { app.player.startRecording() }
            app.waitFor("${case.name}: recording") {
                app.player.state.value.recording == RecordingState.InProgress
            }
            // A stream the phone's decoders refuse never plays, and records nothing: it is stopped
            // after the wait all the same.
            try {
                app.waitFor("${case.name}: 5 seconds recorded", seconds = 20) {
                    app.player.state.value.recording != RecordingState.InProgress ||
                        app.progress().recorded.inWholeSeconds >= 5
                }
            } catch (_: TimeoutException) {
                Log.i(TAG, "${case.name}, $conversion: ${app.progress().recorded} recorded")
            }
            app.onMain { app.player.stopRecording() }
            app.waitFor("${case.name}: the file finished") {
                app.rows("SELECT id FROM recordings WHERE in_progress = 1").isEmpty()
            }
            val messages = app.player.messages.value
            val told =
                if (case.changesFormat && conversion == RecordingConversion.Automatic) {
                    PlayerMessage.FormatChangesConverted
                } else {
                    PlayerMessage.RecordingInterrupted
                }
            assertTrue(
                "$messages",
                messages.all { it == PlayerMessage.RecordingInterrupted || it == told },
            )
            messages.forEach { message -> app.onMain { app.player.messageShown(message) } }
            val rows = recordings()
            if (rows.size > before) {
                assertPlays("${case.name}, $conversion", rows.last())
            } else {
                Log.i(TAG, "${case.name}, $conversion: no file, $messages")
            }
        }
    }

    /** The recordings' rows, oldest first: ID, address, format and size. */
    private fun recordings() =
        app.rows("SELECT id, uri, format, size_bytes FROM recordings ORDER BY id")

    /** The recording [row] plays in the app; what Android's own decoder makes of it is logged. */
    private fun assertPlays(name: String, row: List<String?>) {
        val uri = Uri.parse(row[1])
        val decoded =
            try {
                decode(app.application, uri).let { "${it.frames} frames, ${it.durationUs} us" }
            } catch (e: Exception) {
                "Android's decoder failed: $e"
            }
        Log.i(TAG, "$name, ${row[2]}: ${row[3]} bytes, $decoded")
        app.onMain { app.player.playRecording(checkNotNull(row[0]).toLong()) }
        app.waitFor("$name: the recording plays or ends") {
            app.status() == PlayerStatus.Playing || app.status() == PlayerStatus.Paused
        }
        app.onMain { app.player.pause() }
    }

    /**
     * Saves a station from Add a station's form with the address of [path], and returns whether the
     * form said it could not play it; then saves it all the same, or sees it saved.
     */
    private fun tryInTheForm(path: String): Boolean {
        compose.onNode(hasContentDescription(app.string(R.string.more_options))).performClick()
        compose.waitForNode(item(R.string.menu_add_station))
        compose.onNode(item(R.string.menu_add_station)).performClick()
        compose.showsPage(Destination.AddStation)
        compose.onNode(item(R.string.add_station_enter)).performClick()
        compose.showsPage(Destination.StationForm())
        field(R.string.station_form_name).performTextInput("Hostile $path")
        field(R.string.station_form_stream).performTextInput(app.streams.url(path))
        compose.onNode(item(R.string.station_form_save_station)).performScrollTo().performClick()
        val saved = item(R.string.station_form_open_radio_browser)
        val unplayable = item(R.string.station_form_save_anyway)
        app.waitFor("$path tried", seconds = 20) { shows(saved) || shows(unplayable) }
        if (!shows(unplayable)) return false
        compose.onNode(unplayable).performClick()
        compose.waitForNode(saved)
        return true
    }

    private fun shows(matcher: SemanticsMatcher) =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun item(text: Int) = hasText(app.string(text)) and hasClickAction()

    private fun field(label: Int) =
        compose.onNode(hasSetTextAction() and hasText(app.string(label)))

    /** A stored station whose stream is [answer] on the local streams server. */
    private fun station(n: Int, answer: (RecordedRequest) -> MockResponse): StationEntity {
        val id = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, n)
        app.streams.answer("/hostile-$n", answer)
        app.radioBrowser.answer(
            "/json/url/$id",
            WholeApp.json(app.network.savedResponse("click.json")),
        )
        val station =
            StationEntity(
                id = id,
                name = "Hostile $n",
                url = app.streams.url("/hostile-$n"),
                urlResolved = app.streams.url("/hostile-$n"),
                homepage = "",
                favicon = "",
                tags = "",
                countryCode = "GB",
                state = "",
                codec = "",
                bitrate = 0,
                hls = false,
            )
        runBlocking {
            // The start-up work deletes stations nothing refers to: it ends first.
            app.graph.awaitStartUpWork()
            app.database.stationDao().upsert(listOf(station))
        }
        return station
    }

    /** Whether [station] is the one loaded, its row read: what the player shows is its own. */
    private fun loaded(station: StationEntity) =
        (app.player.state.value.item as? PlayerItem.LiveStation)?.station?.id == station.id

    private fun requests(n: Int) = app.streams.requestsTo("/hostile-$n")

    private class Broken(
        val name: String,
        val bytes: ByteArray,
        val type: String,
        val rate: Int,
        val changesFormat: Boolean = false,
    )

    private fun answer(
        bytes: ByteArray,
        type: String,
        vararg headers: Pair<String, String>,
    ): MockResponse =
        MockResponse.Builder()
            .addHeader("Content-Type", type)
            .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
            .body(Buffer().write(bytes))
            .build()

    /** A server error whose body never ends. */
    private fun endlessError(): MockResponse =
        MockResponse.Builder()
            .code(500)
            .addHeader("Content-Type", "text/html")
            .body(
                object : MockResponseBody {
                    override val contentLength = -1L

                    override fun writeTo(sink: BufferedSink) {
                        val chunk = ByteArray(64 * 1024)
                        try {
                            while (true) {
                                sink.write(chunk)
                                sink.flush()
                            }
                        } catch (_: IOException) {
                            // The app hung up.
                        }
                    }
                },
            )
            .removeHeader("Content-Length")
            .onResponseEnd(SocketEffect.CloseSocket())
            .build()

    private fun mixedOgg() = fixture("opus.ogg") + fixture("vorbis.ogg") + fixture("flac.oga")

    private companion object {
        const val TAG = "HOSTILE"
        const val LC_BYTES_PER_SECOND = 12_000

        val WEB_PAGE =
            ("<!doctype html><html><body>" +
                    "<p>This stream has moved.</p>".repeat(200) +
                    "</body></html>")
                .toByteArray()
    }
}

// What a hostile or broken server sends, made here from the tone fixtures, as the JVM tests'
// HostileBytes.kt makes it, which emulator tests cannot compile against.

private fun noise(size: Int, seed: Int = 1): ByteArray = Random(seed).nextBytes(size)

private fun repeated(bytes: ByteArray, times: Int): ByteArray =
    ByteArray(bytes.size * times) { bytes[it % bytes.size] }

private fun gzipBomb(size: Int): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { gzip ->
        val zeros = ByteArray(64 * 1024)
        repeat(size / zeros.size) { gzip.write(zeros) }
    }
    return out.toByteArray()
}

/** [bytes] with 200 bytes left out after every 8 KB: frames cut short now and then. */
private fun cutShort(bytes: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    var at = 0
    while (at < bytes.size) {
        val end = minOf(at + 8 * 1024, bytes.size)
        out.write(bytes, at, end - at)
        at = end + 200
    }
    return out.toByteArray()
}

/**
 * An ADTS stream, [adts], with damaged headers: every fifth names no sampling rate, and every
 * seventh says its frame is only its header long.
 */
private fun damagedAdts(adts: ByteArray): ByteArray {
    val bytes = adts.copyOf()
    var at = 0
    var frame = 0
    while (at + 7 <= bytes.size) {
        val length =
            ((bytes[at + 3].toInt() and 3) shl 11) or
                ((bytes[at + 4].toInt() and 0xFF) shl 3) or
                ((bytes[at + 5].toInt() and 0xFF) shr 5)
        when {
            frame % 5 == 4 -> bytes[at + 2] = (bytes[at + 2].toInt() or 0x3C).toByte()
            frame % 7 == 6 -> {
                bytes[at + 3] = (bytes[at + 3].toInt() and 0xFC).toByte()
                bytes[at + 4] = 0
                bytes[at + 5] = ((bytes[at + 5].toInt() and 0x1F) or (7 shl 5)).toByte()
            }
        }
        at += length
        frame++
    }
    return bytes
}

/** An Ogg stream, [ogg], with one byte of every page's body after the first two changed. */
private fun badOggCrcs(ogg: ByteArray): ByteArray {
    val bytes = ogg.copyOf()
    var at = 0
    var page = 0
    while (at + 27 <= bytes.size) {
        val segments = bytes[at + 26].toInt() and 0xFF
        val body = (0 until segments).sumOf { bytes[at + 27 + it].toInt() and 0xFF }
        val start = at + 27 + segments
        if (page >= 2 && body > 0) {
            val middle = start + body / 2
            bytes[middle] = (bytes[middle].toInt() xor 0x5A).toByte()
        }
        at = start + body
        page++
    }
    return bytes
}

/** A native FLAC stream, [flac], with one byte changed in every third kilobyte after 8 KB. */
private fun damagedFlac(flac: ByteArray): ByteArray =
    flac.copyOf().also { bytes ->
        for (at in 8 * 1024 until bytes.size step 3 * 1024) {
            bytes[at] = (bytes[at].toInt() xor 0xA5).toByte()
        }
    }
