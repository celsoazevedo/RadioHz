package com.celsoazevedo.radiohz.data

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.api.IcecastList
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.DamagedTables
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork

/**
 * docs/data.md, the Icecast directory: the list is downloaded while the app is on screen, at most
 * once in the chosen interval, only on a network that is not metered when Only on Wi-Fi is on, and
 * stored in one transaction that refreshes the copies it still has; switching it off deletes it.
 * The list comes from a local server and a sample of the real one.
 */
@RunWith(AndroidJUnit4::class)
class RoomIcecastRepositoryTest {
    @get:Rule val log = DebugLogLines()

    private val damaged = DamagedTables()
    private val database = inMemoryDatabase(damaged = damaged)
    private val time = TestTime()
    private val server =
        MockWebServer().apply {
            useHttps(TestTls.shared.serverSockets)
            start()
        }
    private val online = MutableStateFlow(true)
    private val unmetered = MutableStateFlow(true)
    private val settings = MutableStateFlow(Settings(icecastDirectory = true))
    private val scope = backgroundWorkScope()
    private val repository = newRepository()

    /** The repository as a process builds it, with its own refresh gate, on the same database. */
    private fun newRepository(
        online: Flow<Boolean> = this.online,
        unmetered: Flow<Boolean> = this.unmetered,
    ) =
        RoomIcecastRepository(
            database,
            IcecastList(
                testHttpClientFactory()
                    .icecastClient()
                    .newBuilder()
                    .sslSocketFactory(TestTls.shared.clientSockets, TestTls.shared.trustManager)
                    .build(),
                isOnline = { this.online.value },
                address = server.url("/yp.xml"),
            ),
            refreshGate(database, time),
            settings,
            online,
            unmetered,
            scope,
        ) {
            time.now
        }

    /** The app's window on screen: [RoomIcecastRepository.keepUpdated] runs while it is. */
    private var shown: Job? = null

    @After
    fun close() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    @Test
    fun withTheSwitchOnTheListIsDownloadedAndStoredWhileTheAppIsShown() = runTest {
        server.enqueue(sample())

        show()

        awaitUpdatedAt(time.now)
        assertEquals(13, entries())
        assertEquals("/yp.xml", takeRequest().url.encodedPath)
    }

    @Test
    fun theSwitchIsOffByDefaultAndNothingIsDownloaded() = runTest {
        settings.value = Settings()

        show()

        assertNoRequest()
        assertFalse(repository.updateNow())
        assertNoRequest()
    }

    /**
     * The list is downloaded again only once the interval chosen has passed since it was stored,
     * when the app comes on screen; a time ahead of the clock is not within it.
     */
    @Test
    fun aListYoungerThanTheIntervalIsNotDownloadedAgain() = runTest {
        settings.update { it.copy(icecastUpdate = IcecastUpdate.EveryWeek) }
        server.enqueue(sample())
        show()
        val stored = time.now
        awaitUpdatedAt(stored)
        takeRequest()

        time.advance(Duration.ofDays(7).minusSeconds(1))
        showAgain()
        assertNoRequest()
        settings.update { it.copy(icecastUpdate = IcecastUpdate.EveryMonth) }
        time.advance(Duration.ofSeconds(1))
        showAgain()
        assertNoRequest()

        server.enqueue(sample())
        settings.update { it.copy(icecastUpdate = IcecastUpdate.EveryWeek) }
        awaitUpdatedAt(time.now)
        takeRequest()

        server.enqueue(sample())
        time.advance(Duration.ofDays(-1))
        showAgain()
        awaitUpdatedAt(time.now)
    }

    /** docs/settings.md: Update the list is Every 2 weeks unless the user changes it. */
    @Test
    fun byDefaultTheListIsDownloadedAgainAfterTwoWeeks() = runTest {
        server.enqueue(sample())
        show()
        awaitUpdatedAt(time.now)
        takeRequest()

        time.advance(Duration.ofDays(14).minusSeconds(1))
        showAgain()
        assertNoRequest()

        server.enqueue(sample())
        time.advance(Duration.ofSeconds(1))
        showAgain()
        awaitUpdatedAt(time.now)
    }

    @Test
    fun onlyOnWifiWaitsForANetworkThatIsNotMetered() = runTest {
        settings.update { it.copy(icecastWifiOnly = true) }
        unmetered.value = false
        server.enqueue(sample())

        show()
        assertNoRequest()
        unmetered.value = true

        awaitUpdatedAt(time.now)
    }

    /**
     * The same with the app's own watch of the network, whose changes reach the repository on
     * several threads: when mobile data follows a Wi-Fi network that was not metered, with a time
     * offline between the two, the list is never downloaded, however often that happens. The Wi-Fi
     * here has no internet, so the phone is offline on it too and nothing may ever be asked for.
     */
    @Test
    fun onlyOnWifiNeverTakesMobileDataForTheWifiBeforeIt() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val watch = DefaultNetwork(context)
        val callback = shadowOf(connectivity).networkCallbacks.single()
        val wifi = ShadowNetwork.newInstance(1)
        val mobile = ShadowNetwork.newInstance(2)
        settings.update { it.copy(icecastWifiOnly = true) }
        show(newRepository(watch.online, watch.onlineUnmetered))

        var changes = 0
        while (changes < 1_000 && server.requestCount == 0) {
            changes++
            callback.onCapabilitiesChanged(
                wifi,
                networkCapabilities(internet = false, unmetered = true),
            )
            callback.onLost(wifi)
            letItBeHeard()
            callback.onCapabilitiesChanged(mobile, networkCapabilities(internet = true))
            letItBeHeard()
            callback.onLost(mobile)
            letItBeHeard()
        }
        assertNoRequest()

        callback.onCapabilitiesChanged(wifi, networkCapabilities(internet = true, unmetered = true))
        server.enqueue(sample())
        awaitUpdatedAt(time.now)
    }

    @Test
    fun onlyOnWifiIsOffByDefaultSoAMeteredNetworkIsUsed() = runTest {
        unmetered.value = false
        server.enqueue(sample())

        show()

        awaitUpdatedAt(time.now)
    }

    @Test
    fun offlineNothingIsRequestedUntilThePhoneIsBackOnline() = runTest {
        online.value = false
        server.enqueue(sample())

        show()
        assertNoRequest()
        online.value = true

        awaitUpdatedAt(time.now)
    }

    @Test
    fun switchingOffDeletesTheListAndWhenItWasUpdated() = runTest {
        server.enqueue(sample())
        show()
        awaitUpdatedAt(time.now)

        settings.update { it.copy(icecastDirectory = false) }

        repository.status.firstWithin("The list was not deleted") { it.updatedAt == null }
        assertEquals(0, entries())
    }

    /** An update the switch going off overtakes stores nothing. */
    @Test
    fun switchingOffEndsAnUpdateThatRuns() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/xml")
                .headersDelay(2, TimeUnit.SECONDS)
                .body(sampleText())
                .build(),
        )
        show()
        takeRequest()
        repository.status.firstWithin("No update ran") { it.updating }

        settings.update { it.copy(icecastDirectory = false) }

        repository.status.firstWithin("The update did not end") { !it.updating }
        Thread.sleep(2500)
        assertEquals(0, entries())
        assertNull(repository.status.firstWithin("No status") { true }.updatedAt)
    }

    /**
     * An update gives each Icecast copy whose stream address the list still has the entry's name,
     * format and bitrate; a copy of a stream the list no longer has is kept as it is.
     */
    @Test
    fun anUpdateRefreshesTheCopiesTheListStillHas() = runTest {
        val listed = idOf("http://streaming.103radio.fr/128")
        val gone = idOf("https://gone.example/live")
        database
            .stationDao()
            .upsert(
                listOf(
                    stationRow(1, "Old name")
                        .copy(id = listed, codec = "", bitrate = 0, source = StoredSource.ICECAST),
                    stationRow(2, "Left the list")
                        .copy(id = gone, codec = "", bitrate = 0, source = StoredSource.ICECAST),
                ),
            )
        server.enqueue(sample())

        assertTrue(repository.updateNow())

        val refreshed = database.stationDao().stationEntity(listed)
        assertEquals(
            Triple("103 Radio", "MP3", 128),
            refreshed?.let {
                Triple(it.name, it.codec, it.bitrate)
            },
        )
        assertEquals("https://stream.example/1", refreshed?.url)
        assertEquals("Left the list", database.stationDao().stationEntity(gone)?.name)
    }

    /**
     * A failed update keeps the list stored, and the automatic updates back off as a list's
     * refreshes do: the next waits a minute.
     */
    /**
     * Clear cache deletes the list and when it was stored; with the switch on, it is downloaded
     * again the next time the app is on screen, not while it stays there.
     */
    @Test
    fun aDeletedListIsDownloadedAgainTheNextTimeTheAppIsShown() = runTest {
        server.enqueue(sample())
        show()
        awaitUpdatedAt(time.now)
        takeRequest()

        repository.deleteList()

        repository.status.firstWithin("The list was not deleted") { it.updatedAt == null }
        assertEquals(0, entries())
        assertNoRequest()

        server.enqueue(sample())
        time.advance(Duration.ofMinutes(1))
        showAgain()
        awaitUpdatedAt(time.now)
        assertEquals(13, entries())
    }

    /** A list with no entry is a failure: it never replaces the list stored. */
    @Test
    fun anEmptyListKeepsTheListStored() = runTest {
        server.enqueue(sample())
        assertTrue(repository.updateNow())
        val stored = time.now
        time.advance(Duration.ofSeconds(30))
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/xml")
                .body("<directory></directory>")
                .build(),
        )

        assertFalse(repository.updateNow())

        assertEquals(stored, repository.status.firstWithin("No status") { true }.updatedAt)
        assertEquals(13, entries())
    }

    @Test
    fun aFailedUpdateKeepsTheListAndBacksOff() = runTest {
        server.enqueue(sample())
        assertTrue(repository.updateNow())
        val stored = time.now
        takeRequest()
        time.advance(Duration.ofDays(15))
        server.enqueue(MockResponse.Builder().code(500).build())

        show()
        takeRequest()
        repository.status.firstWithin("The update did not end") { !it.updating }
        showAgain()
        assertNoRequest()
        assertEquals(stored, repository.status.firstWithin("No status") { true }.updatedAt)
        assertEquals(13, entries())

        server.enqueue(sample())
        time.advance(Duration.ofMinutes(1))
        showAgain()
        awaitUpdatedAt(time.now)
    }

    /**
     * A new process, as after Android ended the app, waits out the back-off a failed update
     * started, rather than ask the directory again at once.
     */
    @Test
    fun aNewProcessWaitsOutTheBackOff() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        show()
        takeRequest()
        repository.status.firstWithin("The update did not end") { !it.updating }
        awaitKept(true)
        shown?.cancel()

        val next = newRepository()
        time.advance(Duration.ofSeconds(59))
        show(next)
        assertNoRequest()

        server.enqueue(sample())
        time.advance(Duration.ofSeconds(1))
        showAgain(next)
        next.status.firstWithin("The list was not updated") { it.updatedAt == time.now }
        awaitKept(false)
    }

    /**
     * Update, the user's Retry, runs while the automatic updates back off, and ends the back-off.
     */
    @Test
    fun updateNowRunsWhileTheUpdatesBackOff() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        show()
        takeRequest()
        repository.status.firstWithin("The update did not end") { !it.updating }
        awaitKept(true)

        server.enqueue(sample())
        assertTrue(repository.updateNow())
        awaitKept(false)
    }

    /**
     * Switching the directory off ends the back-off with the list: switched on again, it is
     * downloaded at once.
     */
    @Test
    fun switchingOffEndsTheBackOff() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        show()
        takeRequest()
        repository.status.firstWithin("The update did not end") { !it.updating }
        awaitKept(true)

        settings.update { it.copy(icecastDirectory = false) }
        awaitKept(false)
        server.enqueue(sample())
        settings.update { it.copy(icecastDirectory = true) }

        awaitUpdatedAt(time.now)
    }

    /**
     * docs/data.md, damage to each store: a list the database cannot store, as with damage found or
     * a full disk (here its table is damaged), ends that update alone, and backs off as a failure
     * of the server does. The watch goes on while the app is shown, and a change once the back-off
     * has passed tries again.
     */
    @Test
    fun anUpdateTheDatabaseCannotStoreEndsAloneAndTheWatchGoesOn() = runTest {
        damaged.damage("icecast_entries")
        server.enqueue(sample())
        show()
        takeRequest()
        repository.status.firstWithin("The update did not end") { !it.updating }
        // The update ends a moment after it says so; a change before then would wait for it.
        withContext(Dispatchers.IO) { delay(200) }

        damaged.repair()
        time.advance(Duration.ofMinutes(1))
        server.enqueue(sample())
        settings.update { it.copy(icecastUpdate = IcecastUpdate.EveryWeek) }

        takeRequest()
    }

    /**
     * docs/data.md, damage to each store: when the database cannot say when the list was stored,
     * the status says it has not been, rather than fail the page that shows it.
     */
    @Test
    fun aStatusTheDatabaseCannotReadIsNotUpdated() = runTest {
        damaged.damage("refresh_times")

        assertEquals(IcecastStatus(), repository.status.first())
    }

    /** Update now downloads at once on any network, as the user's Retry, once in 30 seconds. */
    @Test
    fun updateNowDownloadsAtOnceOnAnyNetworkAtMostEveryThirtySeconds() = runTest {
        unmetered.value = false
        server.enqueue(sample())
        server.enqueue(sample())

        assertTrue(repository.updateNow())
        takeRequest()
        time.advance(Duration.ofSeconds(29))
        assertFalse(repository.updateNow())
        assertNoRequest()
        time.advance(Duration.ofSeconds(1))
        assertTrue(repository.updateNow())
        assertEquals(time.now, repository.status.firstWithin("No status") { true }.updatedAt)
    }

    /**
     * Update now while an update runs, as a second tap would, waits for that one: one request, and
     * both say it was stored.
     */
    @Test
    fun updateNowWhileAnUpdateRunsWaitsForIt() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/xml")
                .headersDelay(1, TimeUnit.SECONDS)
                .body(sampleText())
                .build(),
        )
        val first = async { repository.updateNow() }
        repository.status.firstWithin("No update ran") { it.updating }

        assertTrue(repository.updateNow())
        assertTrue(first.await())
        takeRequest()
        assertNoRequest()
    }

    /**
     * A list the size of the real one (33,211 entries in 9.4 MB, 13,100 with a stream address, in
     * December 2026) is read and stored whole, and searched through its text index.
     */
    @Test
    fun aListOfTheRealSizeIsStoredWhole() = runTest {
        val document = buildString {
            append("<directory>")
            for (n in 0 until 33_211) {
                val address = if (n < 13_100) "http://stream$n.example:8000/live" else ""
                append("<entry><server_name>Radio $n Jazz</server_name>")
                append("<server_type>audio/mpeg</server_type><bitrate>128</bitrate>")
                append("<samplerate>44100</samplerate><channels>2</channels>")
                append("<listen_url>$address</listen_url>")
                append("<current_song>An artist - A song of some length, $n</current_song>")
                append("<genre>Jazz Blues Soul Funk</genre></entry>")
            }
            append("</directory>")
        }
        assertTrue(document.length > 9_000_000)
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/xml")
                .body(document)
                .build(),
        )

        assertTrue(repository.updateNow())

        assertEquals(13_100, entries())
        val matches =
            database.openHelper.readableDatabase
                .query("SELECT COUNT(*) FROM icecast_search WHERE icecast_search MATCH '\"jaz*\"'")
                .use {
                    it.moveToFirst()
                    it.getInt(0)
                }
        assertEquals(13_100, matches)
    }

    /**
     * docs/features/settings-and-menu.md, the debug log: each update, how it went and the entries
     * downloaded, and a wait for Wi-Fi.
     */
    @Test
    fun theListsUpdatesGoInTheDebugLogWithCounts() = runTest {
        log.on()
        server.enqueue(sample())
        assertTrue(repository.updateNow())
        time.advance(Duration.ofMinutes(1))
        server.enqueue(MockResponse.Builder().code(500).build())
        assertFalse(repository.updateNow())
        repeat(2) { takeRequest() }
        settings.update { it.copy(icecastWifiOnly = true) }
        unmetered.value = false
        show()
        assertNoRequest()

        assertEquals(
            listOf(
                "icecast: list downloaded, 13 entries",
                "icecast: update ended, Retry: Fetched",
                "icecast: download failed: status 500",
                "icecast: update ended, Retry: Failed",
                "icecast: waiting for Wi-Fi",
            ),
            log.lines("icecast: "),
        )
    }

    @Test
    fun whileTheDebugLogIsOffAnUpdateLogsNothing() = runTest {
        server.enqueue(sample())

        assertTrue(repository.updateNow())

        assertEquals(emptyList<String>(), log.lines())
    }

    private fun show(on: RoomIcecastRepository = repository) {
        shown = scope.launch { on.keepUpdated() }
    }

    /** Time for every reader of the network to hear of its change, as between real ones. */
    private fun letItBeHeard() = Thread.sleep(1)

    /** The app leaves the screen and comes back. */
    private fun showAgain(on: RoomIcecastRepository = repository) {
        shown?.cancel()
        show(on)
    }

    /** Waits until the list's failures are kept for the next process, or until none are. */
    private suspend fun awaitKept(kept: Boolean) {
        withContext(Dispatchers.IO) {
            withTimeout(10_000) {
                while (
                    (database.referenceDao().refreshFailure(RoomIcecastRepository.REFRESH_NAME) !=
                        null) != kept
                ) {
                    delay(20)
                }
            }
        }
    }

    private suspend fun awaitUpdatedAt(at: java.time.Instant) {
        repository.status.firstWithin("The list was not updated at $at") {
            it.updatedAt == at && !it.updating
        }
    }

    private fun entries(): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM icecast_entries").use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun takeRequest() =
        checkNotNull(server.takeRequest(10, TimeUnit.SECONDS)) { "No request arrived" }

    private fun assertNoRequest() {
        assertNull(server.takeRequest(300, TimeUnit.MILLISECONDS))
    }

    private fun sampleText(): String =
        checkNotNull(javaClass.getResource("/icecast/yp.xml")) { "No sample" }.readText()

    private fun sample() =
        MockResponse.Builder()
            .addHeader("Content-Type", "application/xml")
            .body(sampleText())
            .build()

    private fun idOf(address: String): String =
        UUID.nameUUIDFromBytes(address.toByteArray(Charsets.UTF_8)).toString()
}
