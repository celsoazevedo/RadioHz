package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SystemBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config

/** One page of Add a station, Help and About, and how to open it from the app menu or Settings. */
class MenuPage(
    private val name: String,
    val destination: Destination,
    /** Opens the page from the frame, then waits until its content shows. */
    val open: HelpAndAboutInEveryWindowTest.() -> Unit,
) {
    override fun toString() = name
}

/**
 * Add a station, Help, About, Open-source licences (with the list the build bundles) and a
 * licence's text (the app's own, the longest, and Apache-2.0) in the windows where room runs short:
 * a small phone of 320 by 640 dp and a phone held sideways (891 by 411 dp), each with text at 100%
 * and 200%, and in the pseudo-locales, long (en-XA) and right to left (ar-XB).
 * - The page alone: no text is cut off, no word is broken, and it is accessible.
 * - The page in the whole frame, with something playing and a phone's system bars: it scrolls clear
 *   of its header and of what is below it, where it has enough to scroll.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class HelpAndAboutInEveryWindowTest(private val page: MenuPage) {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun hasRoomOnASmallPhone() = checkText()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun hasRoomOnASmallPhoneWithLargeText() = checkText()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun hasRoomOnAPhoneSideways() = checkText()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi", fontScale = 2f)
    fun hasRoomOnAPhoneSidewaysWithLargeText() = checkText()

    @Test @Config(qualifiers = "en-rXA-w320dp-h640dp-xhdpi") fun hasRoomForLongText() = checkText()

    @Test @Config(qualifiers = "ar-rXB-w411dp-h891dp-xhdpi") fun hasRoomRightToLeft() = checkText()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun scrollsClearOnASmallPhone() = checkScrolling()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun scrollsClearOnASmallPhoneWithLargeText() = checkScrolling()

    /** With gesture navigation, whose bar stays at the bottom of a phone held sideways. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun scrollsClearOnAPhoneSideways() = checkScrolling(SIDEWAYS_BARS)

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi", fontScale = 2f)
    fun scrollsClearOnAPhoneSidewaysWithLargeText() = checkScrolling(SIDEWAYS_BARS)

    private fun checkText() {
        val licence = (page.destination as? Destination.LicenceText)?.licence ?: APP_LICENCE
        compose.showSettingsPage(
            graph,
            page.destination,
            licences = { context.assets.open(LICENCES_ASSET) },
            licenceText = { context.assets.open(licenceTextAsset(licence)) },
        )
        compose.waitForIdle()

        compose.assertNoTextCutOff()
        // A library's coordinates are one word to the line breaker, often longer than the line
        // on a small phone, so they break where the line ends (docs/features/settings-and-menu.md).
        if (page.destination != Destination.Licences) compose.assertNoWordBroken()
        compose.assertAccessible()
    }

    private fun checkScrolling(bars: SystemBars = PHONE_SYSTEM_BARS) {
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(bars) { RadioHzApp(graph) }
        page.open(this)
        compose.waitForIdle()

        val onPage = hasTestTag(page.destination.toString())
        if (scrolls(onPage)) compose.assertScrollsClear(onPage, bars)
    }

    /** Whether the page has more than it shows. */
    private fun scrolls(onPage: SemanticsMatcher): Boolean =
        compose
            .onAllNodes(
                SemanticsMatcher("scrolls") {
                    val range = it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                    range != null && range.maxValue() > 0f
                } and hasAnyAncestor(onPage),
            )
            .fetchSemanticsNodes()
            .isNotEmpty()

    private fun text(@StringRes id: Int) = context.getString(id)

    /** Opens the app menu's [item]. */
    private fun menu(@StringRes item: Int) {
        compose
            .onAllNodesWithContentDescription(text(R.string.more_options))
            .onFirst()
            .performClick()
        compose.onNode(hasText(text(item)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    /** Opens the page that the row [text] leads to, scrolled into view first. */
    private fun open(text: String) {
        compose.onNode(hasClickAction() and hasText(text)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun waitFor(words: String) {
        compose.waitUntilAtLeastOneExists(hasText(words, substring = true), WAIT)
    }

    /** Opens About, the last item of Settings. */
    private fun openAbout() {
        menu(R.string.menu_settings)
        open(text(R.string.menu_about))
    }

    /** Opens Open-source licences from About, and waits for the list. */
    private fun openLicences() {
        openAbout()
        open(text(R.string.licences_title))
        waitFor(text(R.string.licences_texts))
    }

    companion object {
        private val SIDEWAYS_BARS = SystemBars(statusBar = 24.dp, navigationBar = 24.dp)

        private const val WAIT = 5_000L

        @JvmStatic
        @Parameters(name = "{0}")
        fun pages(): List<Array<Any>> =
            listOf(
                    MenuPage("add a station", Destination.AddStation) {
                        menu(R.string.menu_add_station)
                    },
                    MenuPage("help", Destination.Help) { menu(R.string.menu_help) },
                    MenuPage("about", Destination.About) { openAbout() },
                    MenuPage("licences", Destination.Licences) { openLicences() },
                    MenuPage("app licence", Destination.LicenceText(APP_LICENCE)) {
                        openAbout()
                        open(text(R.string.about_licence))
                        waitFor("Permission is hereby granted")
                    },
                    MenuPage("apache licence", Destination.LicenceText("Apache-2.0")) {
                        openLicences()
                        compose
                            .onNode(hasScrollToIndexAction())
                            .performScrollToNode(hasText("Apache License 2.0"))
                        open("Apache License 2.0")
                        waitFor("Apache License Version 2.0")
                    },
                )
                .map { arrayOf(it) }
    }
}
