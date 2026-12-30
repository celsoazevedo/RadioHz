package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config

/**
 * Every item in a group of icon-led items has its icon (docs/design-system.md, icons): on each page
 * of grouped items, with every item it can show, each row's text starts at the same place, so that
 * a row left without the icon or logo its neighbours lead with, whose text would start at the row's
 * edge, fails. A page whose items lead with nothing passes too, its rows lining up at their edge. A
 * row is an item read as one, as wide as most of the page; buttons inside it are not rows.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h3000dp-xhdpi")
class GroupedItemsLineUpTest(private val state: PageState) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun eachRowsTextStartsInLineWithTheOthers() {
        state.show(compose, graph)
        compose.waitForIdle()

        val starts = rowTextStarts()
        assertTrue("no rows found", starts.isNotEmpty())
        assertEquals(
            "Each row's first text and where it starts: $starts",
            1,
            starts.map { it.second }.distinct().size,
        )
    }

    /** Each row of the page, by its first text, and where that text starts, in pixels. */
    private fun rowTextStarts(): List<Pair<String, Float>> {
        val page =
            compose
                .onNode(
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
                    useUnmergedTree = true,
                )
                .fetchSemanticsNode()
        val rows = mutableListOf<SemanticsNode>()
        fun find(node: SemanticsNode) {
            if (
                node.config.isMergingSemanticsOfDescendants && node.size.width > page.size.width / 2
            )
                rows += node
            else node.children.forEach(::find)
        }
        page.children.forEach(::find)
        return rows.mapNotNull { row ->
            firstText(row)?.let {
                it.config[SemanticsProperties.Text].first().text to it.boundsInRoot.left
            }
        }
    }

    /** The first text in [node] or under it, in the order of the semantics tree. */
    private fun firstText(node: SemanticsNode): SemanticsNode? =
        if (SemanticsProperties.Text in node.config) node
        else node.children.firstNotNullOfOrNull(::firstText)

    companion object {
        /** A station the user added, so that Sources shows one under Add a station. */
        private fun TestAppGraph.withOwnStation() = apply {
            stations.put(
                SampleData.harbourJazz.copy(
                    id = "00000000-0000-4000-8000-000000000001",
                    urlResolved = "",
                    favicon = "",
                    source = StationSource.Own,
                ),
            )
        }

        @JvmStatic
        @Parameters(name = "{0}")
        fun states(): List<Array<Any>> =
            listOf(
                    PageState("settings") { showSettingsPage(it) },
                    PageState("appearance") { showSettingsPage(it, Destination.Appearance) },
                    PageState("sources, with the Icecast directory and a station of one's own") {
                        it.settings.settings.value = Settings(icecastDirectory = true)
                        showSettingsPage(it.withOwnStation(), Destination.Sources)
                    },
                    PageState("playback") { showSettingsPage(it, Destination.Playback) },
                    PageState("playback, Song artwork on") {
                        it.settings.settings.value = Settings(songArtwork = true)
                        showSettingsPage(it, Destination.Playback)
                    },
                    PageState("cast options, casting through this device") {
                        it.settings.settings.value =
                            Settings(castThroughPhone = true, castFormat = CastFormat.Opus)
                        showSettingsPage(it, Destination.CastOptions)
                    },
                    PageState("recording options") {
                        showSettingsPage(it, Destination.RecordingOptions)
                    },
                    PageState("alarm defaults") { showSettingsPage(it, Destination.AlarmDefaults) },
                    PageState("add a station") { showSettingsPage(it, Destination.AddStation) },
                    PageState("about") { showSettingsPage(it, Destination.About) },
                    PageState("about, debug log on") {
                        it.settings.debugLog.value = true
                        showSettingsPage(it, Destination.About)
                    },
                )
                .map { arrayOf(it) }
    }
}
