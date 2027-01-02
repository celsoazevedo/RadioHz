package com.celsoazevedo.radiohz.ui

import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.RadioHzApplication
import com.celsoazevedo.radiohz.RadioHzGraph
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.api.ServerDns
import com.celsoazevedo.radiohz.data.db.PlayReportEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.networkCapabilities
import com.celsoazevedo.radiohz.playback.ACTION_KEEP_LISTENING
import com.celsoazevedo.radiohz.playback.ACTION_SHOW_ALARMS
import com.celsoazevedo.radiohz.playback.ACTION_SHOW_NOW_PLAYING
import com.celsoazevedo.radiohz.playback.runMainLooperUntil
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TEST_USER_AGENT
import com.celsoazevedo.radiohz.ui.alarms.RingingActivity
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The app starts with the real application and the real app graph and shows its first page. The
 * graph is built through the test seam (docs/testing.md, the seam and its guard) with its two ways
 * to the network closed: the client factory looks no name up and may contact no address, and the
 * DNS that finds radio-browser's servers answers nothing. So the test cannot reach the network,
 * whatever the app does, and every try is kept. On a phone without internet the app must make none.
 * The graph's background work is stopped before the test ends.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = AppStartTest.App::class)
class AppStartTest {
    /** The real application, building the real graph over the app's database file. */
    class App : RadioHzApplication() {
        /** Each time the app tried to look a name up or to contact an address, in order. */
        val tries = CopyOnWriteArrayList<String>()

        lateinit var database: RadioHzDatabase
            private set

        override fun createGraph(): RadioHzGraph {
            database =
                Room.databaseBuilder(this, RadioHzDatabase::class.java, RadioHzDatabase.FILE_NAME)
                    .build()
            val clients =
                HttpClientFactory(
                    { TEST_USER_AGENT },
                    { name -> refuse("look up $name") },
                    { address ->
                        tries += "contact $address"
                        false
                    },
                )
            val serverDns =
                ServerDns(
                    addressesOf = { name -> refuse("look up $name") },
                    nameOf = { address -> refuse("name $address") },
                )
            val data =
                DataGraph(this, database, clients, HttpClientFactory::apiClient, serverDns, 443)
            return RadioHzGraph(this, data)
        }

        private fun refuse(attempt: String): Nothing {
            tries += attempt
            throw UnknownHostException(attempt)
        }
    }

    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<App>()

    /** Whether the phone has internet, as the test set it. */
    private var online = false

    @After
    fun stopTheGraph() {
        runBlocking { app.graph.stopBackgroundWork() }
        app.database.close()
        // Checked once the background work has ended, so no try can still be on its way.
        if (!online) assertEquals(emptyList<String>(), app.tries.toList())
    }

    @Test
    fun startsOnItsFirstPageWithTheRealGraphAndNoNetwork() {
        setOnline(false)

        startAndShowTheFirstPage()
    }

    /**
     * Online, a station refresh, as the player asks for one, tries the network: the try is kept and
     * refused, so the test above would see any try the app made without internet.
     */
    @Test
    fun everyTryAtTheNetworkIsKeptAndRefused() {
        setOnline(true)
        startAndShowTheFirstPage()

        runBlocking { app.graph.stations.refreshStation(SampleData.harbourJazz.id) }

        assertTrue(app.tries.toString(), "look up all.api.radio-browser.info" in app.tries)
    }

    /**
     * What opens Alarms, as the launcher's shortcut does, opens the first page when recent apps
     * sends it again.
     */
    @Test
    fun recentAppsDoesNotOpenAlarmsAgain() {
        setOnline(false)
        val shortcut = Intent(app, MainActivity::class.java).setAction(ACTION_SHOW_ALARMS)

        ActivityScenario.launch<MainActivity>(shortcut).use { showsPage(Destination.Alarms) }
        shortcut.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        ActivityScenario.launch<MainActivity>(shortcut).use {
            showsPage(Destination.Stations)
            compose.waitForIdle()
            compose.onNodeWithTag(Destination.Alarms.toString()).assertDoesNotExist()
        }
    }

    /** What Keep listening over the lock screen sends, to an app that is closed and an open one. */
    @Test
    fun anIntentOpensNowPlayingInAClosedAppAndInAnOpenOne() {
        setOnline(false)
        val intent = Intent(app, MainActivity::class.java).setAction(ACTION_SHOW_NOW_PLAYING)

        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            showsPage(Destination.NowPlaying)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            showsPage(Destination.Stations)

            scenario.onActivity {
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent)
            }
            showsPage(Destination.NowPlaying)
        }
    }

    /**
     * Keep listening pressed in the notification on the lock screen comes once the device is
     * unlocked, when the phone's sound may ring in the station's place: the alarm rings on, on its
     * page, and nothing else opens.
     */
    @Test
    fun keepListeningThatComesTooLateShowsTheAlarmThatRingsOn() {
        setOnline(false)
        val ringing = app.graph.alarmControls.ringing
        app.alarms.ringTrial(Alarm(stationId = "gone", hour = 7, minute = 0))
        runMainLooperUntil { ringing.value?.phoneSound == true }
        val pressed = Intent(app, RingingActivity::class.java).setAction(ACTION_KEEP_LISTENING)

        ActivityScenario.launch<RingingActivity>(pressed).use { scenario ->
            assertNotNull(ringing.value)
            compose.waitUntil(FIRST_PAGE_GUARD) {
                compose
                    .onAllNodesWithText("Test alarm", substring = true)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            scenario.onActivity { assertNull(shadowOf(it).nextStartedActivity) }
        }
        app.graph.alarmControls.stop()
    }

    /**
     * The ringing alarm's page is a task of its own beside the app's: before Android 13 it is made
     * again in the language chosen in Settings, and the alarm rings on.
     */
    @Test
    @Config(sdk = [29, 31])
    fun theRingingPageFollowsTheLanguageChosenBeforeAndroid13() {
        setOnline(false)
        val ringing = app.graph.alarmControls.ringing
        app.alarms.ringTrial(Alarm(stationId = "gone", hour = 7, minute = 0))
        runMainLooperUntil { ringing.value?.phoneSound == true }

        ActivityScenario.launch(RingingActivity::class.java).use { page ->
            page.onActivity { assertEquals("Snooze", it.getString(R.string.alarms_snooze)) }
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                screen.onActivity { chooseLanguage(it, Locale.forLanguageTag("de")) }
            }

            page.onActivity {
                assertEquals("Schlummern", it.getString(R.string.alarms_snooze))
                val flags = it.window.attributes.flags
                assertTrue(flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
                assertEquals(AudioManager.STREAM_ALARM, it.volumeControlStream)
                assertFalse(it.isFinishing)
            }
            assertNotNull(ringing.value)
        }
        app.graph.alarmControls.stop()
    }

    /**
     * docs/data.md, play reports: the list is looked at each time the screen comes to the front. A
     * station that comes due after the app was opened leaves the list as the screen comes back; its
     * request is refused here.
     */
    @Test
    fun thePlayReportsGoWhenTheScreenComesBackInTheSameProcess() {
        setOnline(true)
        val reports = app.graph.let { app.database.playReportDao() }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            showsPage(Destination.Stations)
            scenario.moveToState(Lifecycle.State.CREATED)
            runBlocking {
                app.database
                    .referenceDao()
                    .setRefreshTime(
                        RefreshTimeEntity("play_reports", Instant.now() - Duration.ofDays(2)),
                    )
                reports.add(PlayReportEntity(SampleData.harbourJazz.id, ready = true))
            }

            scenario.moveToState(Lifecycle.State.RESUMED)

            runMainLooperUntil { runBlocking { reports.reports() }.isEmpty() }
        }
    }

    private fun setOnline(internet: Boolean) {
        online = internet
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity)
            .setNetworkCapabilities(connectivity.activeNetwork, networkCapabilities(internet))
    }

    private fun startAndShowTheFirstPage() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertEquals(Lifecycle.State.RESUMED, it.lifecycle.currentState) }
            // The frame draws once the settings are read, which happens off the main thread.
            showsPage(Destination.Stations)
        }
    }

    private fun showsPage(page: Destination) {
        compose.waitUntil(FIRST_PAGE_GUARD) {
            compose.onAllNodesWithTag(page.toString()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(page.toString()).assertIsDisplayed()
    }

    companion object {
        /**
         * The guard over the app's first start in a test process, its database and settings opened
         * for the first time: nearly a second on a recent Mac (docs/testing.md, limits on time).
         */
        const val FIRST_PAGE_GUARD = 30_000L
    }
}
