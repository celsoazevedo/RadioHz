package com.celsoazevedo.radiohz.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Duration
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The frame in each arrangement the History and Recording switches give
 * (docs/features/frame-and-navigation.md, what it shows), on the third tab's page where there is
 * one, else on Favourites: light, dark, at 200% and right to left, and beside the rail. Baselines
 * live in src/test/screenshots/frame.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class TabArrangementsScreenshotTest {
    private val compose = createComposeRule()

    /** History's lists are paged ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    /** Two weeks after the sample data, in its year: its days show as dates without a year. */
    private val clock = Clock.offset(TEST_CLOCK, Duration.ofDays(14))

    private fun capture(name: String, settings: Settings) {
        graph.settings.settings.value = settings
        compose.setContent {
            CompositionLocalProvider(LocalClock provides clock) { RadioHzApp(graph) }
        }
        val tab =
            when {
                settings.history -> "History"
                settings.recording -> "Recordings"
                else -> "Favourites"
            }
        compose
            .onNode(
                hasText(tab) and
                    hasAnyAncestor(
                        hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL),
                    ),
            )
            .performClick()
        compose.waitForIdle()
        if (settings.recording && !settings.history) {
            compose.waitUntilAtLeastOneExists(hasText(SampleData.recordingAac.station.name))
        }
        compose.onRoot().captureRoboImage("frame/$name.png")
        compose.assertNoTextCutOff()
    }

    private val recordingsAlone = Settings(history = false)
    private val historyAlone = Settings(recording = false)
    private val neither = Settings(history = false, recording = false)

    @Test fun recordingsAlone() = capture("tabs_recordings_alone", recordingsAlone)

    @Test
    fun recordingsAloneDark() =
        capture("tabs_recordings_alone_dark", recordingsAlone.copy(mode = Mode.Dark))

    @Test
    @Config(fontScale = 2f)
    fun recordingsAloneLargeText() = capture("tabs_recordings_alone_200", recordingsAlone)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun recordingsAloneRightToLeft() = capture("tabs_recordings_alone_rtl", recordingsAlone)

    @Test
    @Config(qualifiers = "+w700dp-h1000dp")
    fun recordingsAloneBesideTheRail() = capture("tabs_recordings_alone_rail", recordingsAlone)

    @Test fun historyAlone() = capture("tabs_history_alone", historyAlone)

    @Test
    fun historyAloneDark() = capture("tabs_history_alone_dark", historyAlone.copy(mode = Mode.Dark))

    @Test
    @Config(fontScale = 2f)
    fun historyAloneLargeText() = capture("tabs_history_alone_200", historyAlone)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun historyAloneRightToLeft() = capture("tabs_history_alone_rtl", historyAlone)

    @Test
    @Config(qualifiers = "+w700dp-h1000dp")
    fun historyAloneBesideTheRail() = capture("tabs_history_alone_rail", historyAlone)

    @Test fun neither() = capture("tabs_neither", neither)

    @Test fun neitherDark() = capture("tabs_neither_dark", neither.copy(mode = Mode.Dark))

    @Test @Config(fontScale = 2f) fun neitherLargeText() = capture("tabs_neither_200", neither)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun neitherRightToLeft() = capture("tabs_neither_rtl", neither)

    @Test
    @Config(qualifiers = "+w700dp-h1000dp")
    fun neitherBesideTheRail() = capture("tabs_neither_rail", neither)
}
