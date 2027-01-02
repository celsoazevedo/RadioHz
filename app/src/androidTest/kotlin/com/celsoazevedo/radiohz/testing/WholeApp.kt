package com.celsoazevedo.radiohz.testing

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.Display.DEFAULT_DISPLAY
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.isOnline
import com.celsoazevedo.radiohz.playback.PlaybackService
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.ui.MainActivity
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import org.junit.Assume.assumeTrue
import org.junit.rules.ExternalResource

/**
 * The whole real app for an emulator test: the application, graph, database, player and playback
 * service that [RadioHzTestRunner] started, against the local servers of [network]
 * (docs/testing.md, whole-app emulator tests). Use it as a rule, `@get:Rule val app = WholeApp()`.
 *
 * Each test runs in a process of its own, and the orchestrator clears the app's data after it. The
 * rule starts a test only once the phone is online, and leaves the rest as it found it: after each
 * test it turns the network back on if the test turned it off, and waits for the phone to be online
 * again, carries out Exit, which stops playback and closes the app's screens, waits for the service
 * and its notification to go, deletes the recordings' files, and stops the graph's background work.
 * A stopped graph cannot be used again, so the tests need the orchestrator's process for each test.
 */
class WholeApp : ExternalResource() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val application: TestRadioHzApplication = ApplicationProvider.getApplicationContext()
    val graph
        get() = application.graph

    val player
        get() = graph.player

    val database
        get() = application.database

    val network
        get() = application.network

    val radioBrowser
        get() = network.radioBrowser

    val streams
        get() = network.streams

    /**
     * The made-up station directory on [radioBrowser]. It answers once a test first reads it, so a
     * test that needs station lists reads it before opening the app.
     */
    val directory: Directory by lazy { Directory(network) }

    private var screens: ComposeTestRule? = null
    private var inTest = false
    private var networkTurnedOff = false
    /** The rotation the screen had before the test first turned it, put back after the test. */
    private var rotationFound: Int? = null
    private var windowChanged = false
    private var activitiesNotKept = false
    private val controllers = mutableListOf<MediaController>()

    /**
     * Waits for the phone to be online. Offline the app asks nothing of radio-browser and each list
     * with nothing saved shows its error (docs/data.md, refreshing), so a test begun while a
     * network turned off before it is still coming back would see the lists fail.
     */
    override fun before() {
        waitForNetwork(on = true)
        inTest = true
    }

    override fun after() {
        // The Compose rule, inside this one, has ended.
        inTest = false
        if (networkTurnedOff) setNetwork(on = true)
        // Fixed in the rotation the test found, upright or sideways: unfixed, the emulator turns
        // to whatever its virtual sensor says.
        rotationFound?.let { instrumentation.uiAutomation.setRotation(it) }
        if (windowChanged) {
            shell("wm size reset")
            shell("wm density reset")
        }
        if (activitiesNotKept) keepActivities(true)
        onMain {
            controllers.forEach { it.release() }
            player.exit()
        }
        waitFor("the service and its notification to go") {
            mediaNotification() == null && !serviceRunning()
        }
        // Recordings are files in shared storage, which clearing the app's data leaves behind.
        waitFor("the recordings to be finished") {
            rows("SELECT id FROM recordings WHERE in_progress = 1").isEmpty()
        }
        rows("SELECT uri FROM recordings").forEach {
            application.contentResolver.delete(Uri.parse(it[0]), null, null)
        }
        runBlocking { graph.stopBackgroundWork() }
    }

    /**
     * Stores a station whose stream is the live tone `lc.aac` on [streams], with song information
     * from [title], and arranges its play report. With [logo], the station's logo is a square of
     * that colour on [streams]; without, it has none and shows the radio icon. While [works] gives
     * false, the stream answers 503, as a broken station does. [homepage] is its website.
     */
    fun givenStation(
        n: Int,
        name: String = "Station $n",
        title: () -> String? = { null },
        logo: Int? = null,
        streamUrl: String? = null,
        homepage: String = "",
        works: () -> Boolean = { true },
    ): StationEntity {
        val id = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, n)
        val audio = fixture("lc.aac")
        streams.answer("/station-$n.aac") {
            if (works()) {
                liveStream(it, audio, LC_BYTES_PER_SECOND, title = title, streamUrl = streamUrl)
            } else {
                MockResponse.Builder().code(503).build()
            }
        }
        if (logo != null) streams.answer("/logo-$n.png", image(logo))
        radioBrowser.answer("/json/url/$id", json(network.savedResponse("click.json")))
        val station =
            StationEntity(
                id = id,
                name = name,
                url = streams.url("/station-$n.aac"),
                urlResolved = streams.url("/station-$n.aac"),
                homepage = homepage,
                favicon = if (logo != null) streams.url("/logo-$n.png") else "",
                tags = "",
                countryCode = "GB",
                state = "",
                codec = "AAC",
                bitrate = 96,
                hls = false,
            )
        runBlocking {
            graph.awaitStartUpWork()
            database.stationDao().upsert(listOf(station))
        }
        return station
    }

    /**
     * The Compose rule for a test that uses the app's screens, which must come after this rule:
     * `@get:Rule(order = 1) val compose = app.composeRule()`. Under it the screens' coroutines run
     * on the rule's clock, which moves only while the test waits on the screen; [waitFor] and
     * [holdsFor] move it too while they wait, so that work the screen does first, such as checking
     * its lists when the phone comes back online, runs before what the test waits for.
     */
    fun composeRule(): ComposeTestRule = createEmptyComposeRule().also { screens = it }

    /**
     * Opens the app's screen, as the launcher does, and returns it. Android lets the app start its
     * service only while it is on screen or through its media session, so tests that play as the
     * user does open it first.
     */
    fun openApp(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(MainActivity::class.java)

    /**
     * Connects a Media3 controller to the playback service from the app's own process, which Media3
     * treats as the app itself. Released after the test.
     */
    fun connectController(): MediaController {
        val service = ComponentName(application, PlaybackService::class.java)
        val token = SessionToken(application, service)
        val controller = MediaController.Builder(application, token).buildAsync().get(10, SECONDS)
        controllers += controller
        return controller
    }

    /** Plays [station] through the real player, as choosing it in the app does. */
    fun play(station: StationEntity) = onMain { player.playStation(station.id) }

    fun status(): PlayerStatus = player.state.value.status

    /**
     * The player's progress (recorded time and size, position, sleep timer), read as a screen reads
     * it, by collecting it: the player may bring it up to date only while something collects it.
     * Polled in [waitFor], each read finds what the read before set going.
     */
    fun progress(): PlayerProgress = runBlocking { player.progress.first() }

    /** The rows [sql] reads from the app's database, each column as text. */
    fun rows(sql: String): List<List<String?>> =
        database.openHelper.readableDatabase.query(sql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(List(cursor.columnCount) { cursor.getString(it) })
                }
            }
        }

    /** The media notification the service shows, or null. */
    fun mediaNotification(): Notification? =
        application
            .getSystemService(NotificationManager::class.java)
            .activeNotifications
            .map { it.notification }
            .firstOrNull { it.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }

    /** Whether the playback service is running. */
    fun serviceRunning(): Boolean =
        @Suppress(
            "DEPRECATION",
        ) // Still returns the caller's own services, which is all this needs.
        application
            .getSystemService(ActivityManager::class.java)
            .getRunningServices(Int.MAX_VALUE)
            .any { it.service.className == PlaybackService::class.java.name }

    /** Whether the playback service is running in the foreground. */
    fun serviceInForeground(): Boolean =
        @Suppress("DEPRECATION")
        application
            .getSystemService(ActivityManager::class.java)
            .getRunningServices(Int.MAX_VALUE)
            .any { it.service.className == PlaybackService::class.java.name && it.foreground }

    /**
     * Turns the emulator's Wi-Fi and mobile data off or on, and waits until the app sees the phone
     * offline or online. Loopback keeps working, so only the app's view of the network changes.
     * Turned back on after the test.
     */
    fun setNetwork(on: Boolean) {
        val verb = if (on) "enable" else "disable"
        networkTurnedOff = !on
        shell("svc wifi $verb")
        shell("svc data $verb")
        waitForNetwork(on)
    }

    /**
     * Waits until the phone is online, or offline, by the app's own meaning (docs/data.md,
     * refreshing). A network turned back on takes time to return: on the emulators, Wi-Fi connects
     * again about four seconds later, and mobile data, where it connects at all, within half a
     * second.
     */
    private fun waitForNetwork(on: Boolean) {
        waitFor(if (on) "the phone to be online" else "the phone to be offline", seconds = 30) {
            isOnline(application) == on
        }
    }

    /**
     * Turns the screen to [rotation], one of UiAutomation's `ROTATION_FREEZE_` values, and keeps it
     * there, as the user turning the phone does. Back to the rotation it had after the test.
     */
    fun rotate(rotation: Int) {
        if (rotationFound == null) rotationFound = rotation()
        instrumentation.uiAutomation.setRotation(rotation)
        instrumentation.waitForIdleSync()
    }

    /**
     * The screen's rotation from its natural orientation, as a `ROTATION_FREEZE_` value: 0 or 2
     * keep a phone upright and a tablet sideways, 1 or 3 turn each the other way.
     */
    fun rotation(): Int =
        application
            .getSystemService(DisplayManager::class.java)
            .getDisplay(DEFAULT_DISPLAY)
            .rotation

    /**
     * Makes the screen [widthDp] by [heightDp] at [densityDpi], as a window resized on a tablet or
     * a desktop: the app's configuration changes and its screen is drawn again for the new size.
     * `wm size` takes the screen in its natural orientation, so on a screen turned from it, such as
     * a tablet held upright, the two are swapped. Restored after the test.
     */
    fun setWindow(widthDp: Int, heightDp: Int, densityDpi: Int = 160) {
        windowChanged = true
        val width = widthDp * densityDpi / 160
        val height = heightDp * densityDpi / 160
        val turned = rotation() % 2 == 1
        shell("wm density $densityDpi")
        shell(if (turned) "wm size ${height}x$width" else "wm size ${width}x$height")
        instrumentation.waitForIdleSync()
    }

    /**
     * Turns Android's "Don't keep activities" on or off: with it on, a screen the user leaves is
     * destroyed with its state saved and its view models cleared, as when Android ends the app in
     * the background, and made again from the saved state when the user returns. Off after the
     * test.
     */
    fun keepActivities(keep: Boolean) {
        // First, so that a test skipped on a version without a code leaves nothing to put back.
        val code = setAlwaysFinishCode()
        activitiesNotKept = !keep
        // The developer option calls the activity manager, which reads the stored setting only when
        // the phone starts; the shell user may make the same call.
        val value = if (keep) 0 else 1
        shell("service call activity $code i32 $value")
        // The activity manager stores what it was given, which shows the call reached it.
        val stored = shell("settings get global always_finish_activities").trim()
        check(stored == value.toString()) { "The activity manager kept $stored, not $value" }
    }

    /**
     * The binder code of IActivityManager.setAlwaysFinish, read from the `TRANSACTION_` constant of
     * `android.app.IActivityManager$Stub` in each emulator image's framework.jar: the app may not
     * read it itself (a hidden API). Codes change between versions, so others skip the test.
     */
    private fun setAlwaysFinishCode(): Int {
        val code = mapOf(29 to 33, 36 to 44, 37 to 50)[Build.VERSION.SDK_INT]
        assumeTrue("No known setAlwaysFinish code on API ${Build.VERSION.SDK_INT}", code != null)
        return checkNotNull(code)
    }

    /** Sends Back as the system's back gesture and button do, to whatever is on screen. */
    fun systemBack() {
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        instrumentation.waitForIdleSync()
    }

    /**
     * Runs [command] as the shell user, which is another user than the app, and returns its output.
     */
    fun shell(command: String): String {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use {
            it.readBytes().decodeToString()
        }
    }

    fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    /**
     * Waits up to [seconds] for [condition], checked on the test's thread, to hold, letting the
     * screens run meanwhile ([composeRule]).
     */
    fun waitFor(what: String, seconds: Int = 20, condition: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > end) {
                throw TimeoutException(
                    "Waited $seconds s for $what; the player: ${player.state.value}",
                )
            }
            pause()
        }
    }

    /**
     * Checks that [condition] holds for the whole of [seconds], letting the screens run meanwhile
     * ([composeRule]), so that what they would do shows.
     */
    fun holdsFor(what: String, seconds: Int, condition: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < end) {
            check(condition()) {
                "Expected $what for $seconds s; the player: ${player.state.value}"
            }
            pause()
        }
    }

    /**
     * Checks that the station playing plays on for the whole of [seconds], with [also] holding at
     * every look, and that its sound is there at the end. The sound may break for less than
     * [BREAK_SECONDS]: the player holds only about two and a half seconds of the tone, so on a busy
     * emulator it runs out for a moment with nothing wrong, and the player is Reconnecting. Nothing
     * else passes: a station started again is Connecting until it sounds, and one that is paused or
     * held by a call is Paused.
     */
    fun keepsPlaying(what: String, seconds: Int, also: () -> Boolean = { true }) {
        var sounded = System.nanoTime()
        holdsFor(what, seconds) {
            val status = status()
            val now = System.nanoTime()
            if (status == PlayerStatus.Playing) sounded = now
            val shortBreak =
                status == PlayerStatus.Reconnecting &&
                    now - sounded < BREAK_SECONDS * 1_000_000_000L
            (status == PlayerStatus.Playing || shortBreak) && also()
        }
        waitFor("sound", BREAK_SECONDS) { status() == PlayerStatus.Playing }
    }

    /**
     * Sleeps between two checks of a wait, and moves the Compose rule's clock, if the test has one,
     * on by as long, as a phone's screens run while time passes.
     */
    private fun pause() {
        Thread.sleep(PAUSE_MILLIS)
        if (inTest) screens?.mainClock?.advanceTimeBy(PAUSE_MILLIS, ignoreFrameDuration = true)
    }

    companion object {
        private const val PAUSE_MILLIS = 50L

        /** How long the sound of a station that plays on may break ([keepsPlaying]). */
        private const val BREAK_SECONDS = 10

        /**
         * How long a wait for a song saved to Tracks takes at most: its title must stay 60 seconds
         * of the stream's sound (docs/data.md, history), after the station has connected.
         */
        const val SONG_SAVED_SECONDS = 90

        /** `lc.aac` is 3 seconds of AAC-LC at 96 kbit/s (scripts/make-recording-fixtures.py). */
        const val LC_BYTES_PER_SECOND = 12_000

        /** A JSON answer, as radio-browser gives. */
        fun json(body: String): MockResponse =
            MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

        /** A PNG answer: a 96 px square of [colour]. */
        fun image(colour: Int): MockResponse {
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(colour)
            val png =
                ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return MockResponse.Builder()
                .addHeader("Content-Type", "image/png")
                .body(Buffer().write(png.toByteArray()))
                .build()
        }

        /** Whether [bitmap]'s centre is [colour], within rounding. */
        fun centreIs(bitmap: Bitmap, colour: Int): Boolean {
            val pixel = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
            return listOf(Color::red, Color::green, Color::blue).all { channel ->
                kotlin.math.abs(channel(pixel) - channel(colour)) <= 8
            }
        }
    }
}
