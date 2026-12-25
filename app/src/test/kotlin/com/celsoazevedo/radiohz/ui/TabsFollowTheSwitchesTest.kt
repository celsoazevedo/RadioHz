package com.celsoazevedo.radiohz.ui

import android.content.pm.ShortcutManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/features/frame-and-navigation.md, what it shows: the tabs follow the History and Recording
 * switches, in the bar and the rail, with History's own tabs inside; the app opens on the start
 * page, Automatic's by the favourites there are, and on Stations when that page's tab is hidden; a
 * tab switched off takes its pages with it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class TabsFollowTheSwitchesTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's lists are paged ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private fun show(settings: Settings = Settings()) {
        graph.settings.settings.value = settings
        compose.setContent { RadioHzApp(graph) }
    }

    private fun navigation() = hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL)

    /** The tabs' labels, in order, in the bar or the rail. */
    private fun tabs(): List<String> =
        compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and inBar())
            .fetchSemanticsNodes()
            .map { node ->
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString()
            }

    private fun inBar() = hasAnyAncestor(navigation())

    private fun tab(name: String) = compose.onNode(hasText(name) and inBar())

    /** The History page's own tabs, in order. */
    private fun historyTabs(): List<String> =
        HistoryTab.entries
            .map { listOf("Listening", "Tracks", "Recordings")[it.ordinal] }
            .filter { name ->
                compose
                    .onAllNodes(
                        hasText(name) and
                            SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and
                            !inBar(),
                    )
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

    private fun assertArrangement(history: Boolean, recording: Boolean) {
        show(Settings(history = history, recording = recording))
        val third =
            when {
                history -> listOf("History")
                recording -> listOf("Recordings")
                else -> emptyList()
            }
        assertEquals(listOf("Stations", "Favourites") + third, tabs())
        if (third.isEmpty()) return
        tab(third.single()).performClick()
        compose.waitForIdle()
        val inside =
            (if (history) listOf("Listening", "Tracks") else emptyList()) +
                (if (recording) listOf("Recordings") else emptyList())
        // One tab is no tab row: the page shows it alone, titled by it.
        assertEquals(inside.takeIf { it.size > 1 }.orEmpty(), historyTabs())
        tab(third.single()).assertIsSelected()
        compose.assertAccessible()
    }

    @Test fun bothOnShowHistoryWithItsThreeTabs() = assertArrangement(true, true)

    @Test fun historyOffShowsRecordingsAloneWithNoTabRow() = assertArrangement(false, true)

    @Test fun recordingOffShowsHistoryWithListeningAndTracks() = assertArrangement(true, false)

    @Test fun bothOffLeaveStationsAndFavourites() = assertArrangement(false, false)

    @Test
    @Config(qualifiers = "en-rGB-w700dp-h1000dp-xhdpi")
    fun theRailFollowsTheSwitchesToo() {
        assertArrangement(false, true)
    }

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp-xhdpi")
    fun theRailBesideThePaneFollowsTheSwitches() {
        graph.player.state.value = SampleData.playing
        assertArrangement(false, false)
    }

    /** Recordings alone: the History page is titled Recordings and shows the recordings. */
    @Test
    fun recordingsAloneShowTheRecordings() {
        show(Settings(history = false))

        tab("Recordings").performClick()

        compose.waitUntilAtLeastOneExists(hasText(SampleData.recordingAac.station.name), 5_000)
        compose.onNode(hasText("Recordings") and !inBar()).assertIsDisplayed()
    }

    /**
     * Recordings alone keep selecting, the storage cards and Delete history, whose window keeps its
     * three choices (docs/features/history.md, delete history).
     */
    @Test
    fun recordingsAloneKeepSelectingTheCardsAndDeleteHistory() {
        show(Settings(history = false))
        tab("Recordings").performClick()
        val name = SampleData.recordingAac.station.name
        compose.waitUntilAtLeastOneExists(hasText(name), 5_000)

        compose.onNodeWithText("Music/RadioHz").assertIsDisplayed()
        compose.onNode(hasText(name) and hasClickAction() and !inBar()).performTouchInput {
            longClick()
        }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close selection").performClick()

        compose.onNodeWithContentDescription("Delete history").performClick()
        listOf("Listening history", "Tracks", "Recordings").forEach {
            compose.onNode(hasText(it) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        }
    }

    @Test
    fun theAppOpensOnTheStartPage() {
        show(Settings(startPage = StartPage.Favourites))

        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()
        tab("Favourites").assertIsSelected()
    }

    /** The page the app opens on, now: the one on top, with its tab selected. */
    private fun assertOpenOn(page: Destination, name: String) {
        compose.onNodeWithTag(page.toString()).assertIsDisplayed()
        tab(name).assertIsSelected()
    }

    @Test
    fun automaticWithNoFavouriteOpensOnStations() {
        graph.favourites.put(emptyList())
        show(Settings(startPage = StartPage.Automatic))

        assertOpenOn(Destination.Stations, "Stations")
    }

    @Test
    fun automaticWithAFavouriteOpensOnFavourites() {
        graph.favourites.put(SampleData.favourites.take(1))
        show(Settings(startPage = StartPage.Automatic))

        assertOpenOn(Destination.Favourites, "Favourites")
        // Over Stations, as a tab chosen is, so Back returns to Stations.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    /** Each time the app opens afresh, Automatic follows the favourites there are then. */
    @Test
    fun automaticFollowsTheFavouritesEachTimeTheAppOpens() {
        var opened by mutableIntStateOf(0)
        graph.settings.settings.value = Settings(startPage = StartPage.Automatic)
        compose.setContent { key(opened) { RadioHzApp(graph) } }
        assertOpenOn(Destination.Favourites, "Favourites")

        graph.favourites.put(emptyList())
        compose.waitForIdle()
        // The pages shown stay as they are while the app is open.
        assertOpenOn(Destination.Favourites, "Favourites")
        opened++
        compose.waitForIdle()
        assertOpenOn(Destination.Stations, "Stations")

        runBlocking { graph.favourites.add(SampleData.favourites.first().station.id) }
        opened++
        compose.waitForIdle()
        assertOpenOn(Destination.Favourites, "Favourites")
    }

    @Test
    fun aPageChosenWinsOverTheFavourites() {
        show(Settings(startPage = StartPage.Stations))
        assertOpenOn(Destination.Stations, "Stations")
    }

    @Test
    fun favouritesChosenOpensOnThemWithNoFavourite() {
        graph.favourites.put(emptyList())
        show(Settings(startPage = StartPage.Favourites))

        assertOpenOn(Destination.Favourites, "Favourites")
    }

    /**
     * Nothing is drawn until the app knows whether there is a favourite, so it never shows Stations
     * and then Favourites.
     */
    @Test
    fun automaticDrawsNothingUntilItKnowsWhetherThereIsAFavourite() {
        graph.favourites.reads.value = Reads.Hang
        show(Settings(startPage = StartPage.Automatic))

        compose.onAllNodes(navigation()).assertCountEquals(0)
        compose.onAllNodesWithTag(Destination.Stations.toString()).assertCountEquals(0)

        graph.favourites.reads.value = Reads.Answer
        compose.waitForIdle()

        assertOpenOn(Destination.Favourites, "Favourites")
    }

    @Test
    fun automaticWithFavouritesThatCannotBeReadOpensOnStations() {
        graph.favourites.reads.value = Reads.Fail
        show(Settings(startPage = StartPage.Automatic))

        assertOpenOn(Destination.Stations, "Stations")
    }

    /** Pages Android brings back show as they were, whatever Automatic gives now. */
    @Test
    fun thePagesBroughtBackAreKept() {
        val restoration = StateRestorationTester(compose)
        graph.settings.settings.value = Settings(startPage = StartPage.Automatic)
        restoration.setContent { RadioHzApp(graph) }
        assertOpenOn(Destination.Favourites, "Favourites")
        tab("History").performClick()
        compose.waitForIdle()

        restoration.emulateSavedInstanceStateRestore()

        assertOpenOn(Destination.History(), "History")
    }

    @Test
    fun theThirdTabAsStartPageOpensOnItWhateverItsName() {
        show(Settings(startPage = StartPage.History, history = false))

        compose.onNodeWithTag(Destination.History().toString()).assertIsDisplayed()
        tab("Recordings").assertIsSelected()
    }

    @Test
    fun aHiddenStartPageGivesStations() {
        show(Settings(startPage = StartPage.History, history = false, recording = false))

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        tab("Stations").assertIsSelected()
    }

    /** Back from the start page returns to Stations, as from a tab chosen. */
    @Test
    fun backFromTheStartPageReturnsToStations() {
        show(Settings(startPage = StartPage.Favourites))

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    /** The first alarm makes Alarms a tab, wherever it comes from, and it stays with none left. */
    @Test
    fun theFirstAlarmBringsTheAlarmsTab() {
        show()
        assertEquals(listOf("Stations", "Favourites", "History"), tabs())

        val id = addAlarm()
        compose.waitForIdle()

        assertEquals(listOf("Stations", "Favourites", "History", "Alarms"), tabs())
        tab("Alarms").performClick()
        compose.waitForIdle()
        tab("Alarms").assertIsSelected()
        compose.onNodeWithTag(Destination.Alarms.toString()).assertIsDisplayed()
        compose.onAllNodes(hasContentDescription("Back")).assertCountEquals(0)
        compose.assertAccessible()

        runBlocking { graph.alarms.delete(listOf(id)) }
        compose.waitForIdle()

        tab("Alarms").assertIsSelected()
    }

    @Test
    fun theAlarmsTabSwitchedOffStaysOffWithAnotherAlarm() {
        show(Settings(alarmsTab = false))

        addAlarm()
        compose.waitForIdle()

        assertEquals(listOf("Stations", "Favourites", "History"), tabs())
    }

    /** Switched off, the page that is open stays, with a back button, as the menu opens it. */
    @Test
    fun theAlarmsTabSwitchedOffLeavesItsPageAsOneOfTheMenus() {
        show(Settings(alarmsTab = true, startPage = StartPage.Alarms))
        assertOpenOn(Destination.Alarms, "Alarms")

        graph.settings.settings.update { it.copy(alarmsTab = false) }
        compose.waitForIdle()

        tab("Stations").assertIsSelected()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    /** Alarms off: its tab and its page go, and nothing in the app or its shortcut leads there. */
    @Test
    fun alarmsSwitchedOffLeaveTheTabsTheMenusAndTheLauncher() {
        val show = MutableSharedFlow<Destination>(extraBufferCapacity = 1)
        graph.settings.settings.value = Settings(alarmsTab = true, startPage = StartPage.Alarms)
        compose.setContent { RadioHzApp(graph, show) }
        assertOpenOn(Destination.Alarms, "Alarms")
        assertEquals(listOf("Alarms"), shortcuts())

        graph.settings.settings.update { it.copy(alarms = false) }
        compose.waitForIdle()

        assertEquals(listOf("Stations", "Favourites", "History"), tabs())
        assertOpenOn(Destination.Stations, "Stations")
        assertEquals(emptyList<String>(), shortcuts())
        show.tryEmit(Destination.Alarms)
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Alarms.toString()).assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNode(hasText("Settings") and hasAnyAncestor(isPopup())).assertExists()
        compose.onNode(hasText("Alarms") and hasAnyAncestor(isPopup())).assertDoesNotExist()

        graph.settings.settings.update { it.copy(alarms = true) }
        compose.waitForIdle()
        assertEquals(listOf("Stations", "Favourites", "History", "Alarms"), tabs())
        assertEquals(listOf("Alarms"), shortcuts())
    }

    /** What the launcher offers on the app's icon. */
    private fun shortcuts() =
        compose.activity.getSystemService(ShortcutManager::class.java).dynamicShortcuts.map {
            it.shortLabel.toString()
        }

    private fun addAlarm() = runBlocking {
        graph.alarms.save(Alarm(stationId = SampleData.harbourJazz.id, hour = 7, minute = 0))
    }

    /** A switch changed while its page shows: the tab goes, and the page with it. */
    @Test
    fun bothSwitchedOffTakeTheHistoryPageAway() {
        show()
        tab("History").performClick()
        compose.onNodeWithTag(Destination.History().toString()).assertIsDisplayed()

        graph.settings.settings.update { it.copy(history = false, recording = false) }
        compose.waitForIdle()

        compose.onAllNodesWithTag(Destination.History().toString()).assertCountEquals(0)
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        assertEquals(listOf("Stations", "Favourites"), tabs())
    }

    /** History switched off on the History page: the page stays, with the recordings alone. */
    @Test
    fun historySwitchedOffLeavesTheRecordings() {
        show()
        tab("History").performClick()
        compose.waitForIdle()

        graph.settings.settings.update { it.copy(history = false) }
        compose.waitForIdle()

        compose.onNodeWithTag(Destination.History().toString()).assertIsDisplayed()
        tab("Recordings").assertIsSelected()
        assertEquals(emptyList<String>(), historyTabs())
        compose.waitUntilAtLeastOneExists(hasText(SampleData.recordingAac.station.name), 5_000)
    }

    /**
     * Recording switched off on a recording's details: the page leaves with Recordings, and History
     * shows with Listening and Tracks.
     */
    @Test
    fun recordingSwitchedOffTakesARecordingsDetailsAway() {
        show()
        tab("History").performClick()
        compose.waitForIdle()
        compose
            .onNode(
                hasText("Recordings") and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and
                    !inBar(),
            )
            .performClick()
        compose.waitUntilAtLeastOneExists(hasText(SampleData.recordingAac.station.name), 5_000)
        val name = isolated(SampleData.recordingAac.station.name, Locale.UK)
        compose
            .onNode(
                hasContentDescription(
                    "More options for the recording of $name from ",
                    substring = true,
                ),
            )
            .performClick()
        compose.onNodeWithText("Details").performClick()
        compose.waitForIdle()
        val details = Destination.RecordingDetails(SampleData.recordingAac.id).toString()
        compose.onNodeWithTag(details).assertIsDisplayed()

        graph.settings.settings.update { it.copy(recording = false) }
        compose.waitForIdle()

        compose.onAllNodesWithTag(details).assertCountEquals(0)
        assertEquals(listOf("Listening", "Tracks"), historyTabs())
    }
}
