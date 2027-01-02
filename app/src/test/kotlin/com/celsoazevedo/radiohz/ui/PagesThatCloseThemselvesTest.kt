package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.playback.StreamCheck
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A page that closes by itself, as a form once it has saved, closes only while it is the page on
 * top (docs/features/frame-and-navigation.md, how it is built): one the user has just left, or
 * opened Now playing over, never closes the page they are on, though it is still drawn. Nor does a
 * second tap on Now playing's Close.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PagesThatCloseThemselvesTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's lists are paged ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    /**
     * Holds the save of a form until it is completed: its try of the address, or Edit station's.
     */
    private val hold = CompletableDeferred<Boolean>()

    private val asked = Channel<Destination>(Channel.UNLIMITED)

    /** The app on Favourites, playing, with [pages] opened over it in turn. */
    private fun show(vararg pages: Destination) {
        graph.player.state.value = SampleData.playing
        val held =
            object : AppGraph by graph {
                override val streamCheck = StreamCheck { hold.await() }

                override val stationEdits =
                    object : StationEditRepository by graph.stationEdits {
                        override suspend fun save(
                            stationId: String,
                            name: String,
                            logo: String,
                            website: String,
                        ) {
                            hold.await()
                        }
                    }
            }
        compose.setContent { RadioHzApp(held, asked.receiveAsFlow()) }
        page(Destination.Favourites).assertIsDisplayed()
        pages.forEach {
            asked.trySend(it)
            compose.waitForIdle()
        }
        page(pages.last()).assertIsDisplayed()
    }

    private fun page(destination: Destination) = compose.onNodeWithTag(destination.toString())

    private fun back() = compose.runOnUiThread {
        compose.activity.onBackPressedDispatcher.onBackPressed()
    }

    /** Fills the form of a station to add and saves it; the address is being tried. */
    private fun save() {
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Mine FM")
        compose
            .onNode(hasSetTextAction() and hasText("Stream address"))
            .performTextInput("https://mine.example/live")
        compose
            .onNode(hasClickAction() and hasText("Save station"))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
    }

    /** Opens Now playing over the page, and has [end] end it while it still moves away. */
    private fun coverThen(end: suspend () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.mainClock.advanceTimeBy(50)
        runBlocking { end() }
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        page(Destination.NowPlaying).assertIsDisplayed()
    }

    @Test
    fun aFormSavedInTheFrameItIsLeftClosesNoOtherPage() {
        show(Destination.AddStation, Destination.StationForm())
        save()

        compose.mainClock.autoAdvance = false
        back()
        hold.complete(true)
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        page(Destination.AddStation).assertIsDisplayed()
    }

    /** Back on top, the form then closes, with Add a station under it, and the frame says so. */
    @Test
    fun aFormSavedUnderNowPlayingClosesOnceItIsBackOnTop() {
        show(Destination.AddStation, Destination.StationForm())
        save()

        coverThen { hold.complete(true) }
        back()

        page(Destination.Favourites).assertIsDisplayed()
        page(Destination.StationForm()).assertDoesNotExist()
        page(Destination.AddStation).assertDoesNotExist()
        compose.onNodeWithText("Mine FM added to favourites.", substring = true).assertIsDisplayed()
    }

    @Test
    fun editStationSavedUnderNowPlayingClosesOnceItIsBackOnTop() {
        val edit = Destination.EditStation(SampleData.harbourJazz.id)
        show(edit)
        compose.onNode(hasClickAction() and hasText("Save")).performScrollTo().performClick()

        coverThen { hold.complete(true) }
        back()

        page(Destination.Favourites).assertIsDisplayed()
        page(edit).assertDoesNotExist()
        compose.onNodeWithText("Changes saved").assertIsDisplayed()
    }

    @Test
    fun theDetailsOfARecordingGoneUnderNowPlayingCloseOnceBackOnTop() {
        val history = Destination.History(HistoryTab.Recordings)
        val details = Destination.RecordingDetails(SampleData.recordingAac.id)
        show(history, details)

        coverThen { graph.recordingIndex.remove(SampleData.recordingAac.id) }
        back()

        page(history).assertIsDisplayed()
        page(details).assertDoesNotExist()
    }

    @Test
    fun aSessionGoneUnderNowPlayingClosesOnceBackOnTop() {
        val history = Destination.History()
        val session = Destination.Session(SampleData.sessionWithSongs.id)
        show(history, session)

        coverThen { graph.history.deleteSessions(listOf(SampleData.sessionWithSongs.id)) }
        back()

        page(history).assertIsDisplayed()
        page(session).assertDoesNotExist()
    }

    /** The second of two quick taps comes while Now playing still sinks: it is for no page. */
    @Test
    fun nowPlayingsCloseTappedTwiceClosesOnlyNowPlaying() {
        show(Destination.AddStation, Destination.NowPlaying)

        compose.mainClock.autoAdvance = false
        val close = compose.onNodeWithContentDescription("Close player")
        close.performClick()
        close.performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        page(Destination.AddStation).assertIsDisplayed()
    }

    /**
     * The second tap comes once Now playing has sunk from under the finger, where the page beneath
     * has its Back: it is still for no page. Once Now playing has gone, Back takes a tap again.
     */
    @Test
    fun aSecondTapWhereNowPlayingsCloseWasLeavesThePageBeneathOpen() {
        show(Destination.AddStation, Destination.NowPlaying)

        compose.mainClock.autoAdvance = false
        val close = compose.onNodeWithContentDescription("Close player")
        val finger = close.fetchSemanticsNode().boundsInRoot.center
        close.performClick()
        compose.mainClock.advanceTimeBy(200)
        compose.onRoot().performTouchInput { click(finger) }
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        page(Destination.AddStation).assertIsDisplayed()

        compose.onRoot().performTouchInput { click(finger) }

        page(Destination.AddStation).assertDoesNotExist()
    }
}
