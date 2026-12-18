package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.isWholeOnOneLine
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every page has room for its content in the whole frame, at the narrowest window of each kind
 * (docs/design-system.md, adaptive layout): 840 by 610 dp, as narrow as expanded goes, with no
 * pane; 1,200 by 800 dp, as narrow as a window with the pane goes; and 1,280 by 800 dp, a tablet
 * held sideways. Something plays, so the pane or the mini player shows. Names keep their words
 * whole, the bitrate labels and the playing marker stay whole on one line, and no text is cut off.
 */
@RunWith(AndroidJUnit4::class)
class PagesHaveRoomTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    @Test @Config(qualifiers = "en-rGB-w840dp-h610dp") fun at840By610() = checkEveryPage()

    @Test @Config(qualifiers = "en-rGB-w1200dp-h800dp") fun at1200By800() = checkEveryPage()

    @Test @Config(qualifiers = "en-rGB-w1280dp-h800dp") fun at1280By800() = checkEveryPage()

    private fun checkEveryPage() {
        graph.stations.setList(
            ListKey.PopularInCountry(Country("GB")),
            ListState.Showing(SampleData.stations.take(4)),
        )
        graph.stations.setList(ListKey.Genre("jazz"), ListState.Showing(SampleData.stations))
        graph.player.state.value = SampleData.playing
        graph.opensOnStations()
        compose.setContent { RadioHzApp(graph) }
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)
        checkPage("Stations home")

        val worldwide = hasText("Popular worldwide") and isHeading()
        compose
            .onNode(hasScrollToIndexAction() and hasAnyAncestor(onPage(Destination.Stations)))
            .performScrollToNode(worldwide)
        compose.onNode(worldwide).performClick()
        compose.waitUntilAtLeastOneExists(onPage(Destination.StationList(ListKey.PopularWorldwide)))
        checkPage("a full list of stations")

        tab("Favourites").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Playing now"))
        checkPage("Favourites as a list")

        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.waitUntilAtLeastOneExists(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing now"),
        )
        checkPage("Favourites as a grid")

        tab("History").performClick()
        compose.waitUntilAtLeastOneExists(hasText(SampleData.quietHours.name))
        checkPage("History, Listening")

        compose.onNodeWithText("Tracks").performClick()
        // A song only Tracks shows: the chosen session's songs are from another day.
        compose.waitUntilAtLeastOneExists(hasText("Station identification", substring = true))
        checkPage("History, Tracks")

        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    private fun tab(name: String) =
        compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(FrameTags.RAIL)))

    private fun onPage(destination: Destination) = hasTestTag(destination.toString())

    /** What the pages lack room for, so that one test reports every page. */
    private val problems = mutableListOf<String>()

    /** What [page] shows has room: whole words, whole labels and markers, nothing cut off. */
    private fun checkPage(page: String) {
        fun check(assertion: () -> Unit) {
            try {
                assertion()
            } catch (e: AssertionError) {
                problems += "On $page: ${e.message}"
            }
        }
        val labels = hasText(" kbps", substring = true) or hasText("Playing now")
        check { compose.assertNoTextCutOff() }
        check { compose.assertNoWordBroken() }
        check {
            compose.onAllNodes(labels, useUnmergedTree = true).assertAll(isWholeOnOneLine())
        }
    }
}
