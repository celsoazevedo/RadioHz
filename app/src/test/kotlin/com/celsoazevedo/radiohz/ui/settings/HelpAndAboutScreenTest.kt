package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.BuildConfig
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.rules.SourceTree
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Each state and action of Help, About, About › Open-source licences and About › A licence's text
 * (docs/features/settings-and-menu.md).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class HelpAndAboutScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private val navigator = RecordingNavigator()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The web page the app last asked the browser to open. */
    private fun openedPage(): String? {
        val intent =
            shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
                .nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        return intent.dataString
    }

    /** The row whose first line is [text], which reads where it goes. */
    private fun link(text: String) = compose.onNode(hasClickAction() and hasText(text))

    /** The text of each row of the list, as the row reads it: its lines, in order. */
    private fun rows(): List<List<String>> =
        compose
            .onAllNodes(
                hasAnyAncestor(hasScrollToIndexAction()) and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            )
            .fetchSemanticsNodes()
            .map { node -> node.config[SemanticsProperties.Text].map { it.text } }
            .filter { it.size == 2 }

    /**
     * What a screen reader reads on the page under its header, one line for each place it stops, in
     * order ([screenReaderStops]): the header's Back and title are left out.
     */
    private fun readInOrder(): List<String> {
        val stops = compose.screenReaderStops()
        assertEquals("Back [button] {click}", stops[0])
        assertTrue(stops[1], stops[1].endsWith(" [heading]"))
        return stops.drop(2)
    }

    /**
     * The version name the build gives the app, in its build script; the manifest in the source has
     * none, so the package's version name, which About shows, can come only from there.
     */
    private fun builtVersionName(): String {
        val script = File(SourceTree.root, "app/build.gradle.kts").readText()
        return Regex("""versionName = "([^"]+)"""").find(script)!!.groupValues[1]
    }

    private fun scrollPlace(): Float =
        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()

    /** The texts shown that end in an ellipsis, cut at their line limit. */
    private fun ellipsizedTexts(): List<String> =
        compose
            .onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                useUnmergedTree = true,
            )
            .fetchSemanticsNodes()
            .mapNotNull { node ->
                val layouts = mutableListOf<TextLayoutResult>()
                assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts))
                layouts.singleOrNull()?.takeIf { it.isLineEllipsized(it.lineCount - 1) }
            }
            .map { it.layoutInput.text.text }

    /** Leaves the phone with no app to open a web page, as one without a browser. */
    private fun withNoBrowser() {
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .checkActivities(true)
    }

    /**
     * In a window tall enough for the whole page: the accessibility check counts a row scrolled out
     * of view as having no touch target.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun helpShowsItsTopicsAsHeadings() {
        compose.showSettingsPage(graph, Destination.Help, navigator)

        compose.onNodeWithText("Help").assert(isHeading())
        listOf(
                "Finding stations",
                "Favourites",
                "Now playing",
                "Sleep timer",
                "Adding a station",
                "More stations",
                "If the sound stops",
                "History",
                "Recording",
                "Stations that cannot be recorded",
                "Backups",
                "Exit",
            )
            .forEach { compose.onNodeWithText(it).performScrollTo().assert(isHeading()) }
        compose.onNodeWithText("Music/RadioHz", substring = true).assertExists()
        // Help holds only the instructions: Report a problem is About's.
        compose.onAllNodesWithText("Report a problem", substring = true).assertCountEquals(0)
        compose.assertAccessible()
    }

    /**
     * Now playing's topic names the player at the bottom without calling it small, as on a window
     * with the pane there is no small player, and says the player stays open there.
     */
    @Test
    fun helpSaysNowPlayingStaysOpenOnLargerScreens() {
        compose.showSettingsPage(graph, Destination.Help, navigator)

        compose
            .onNodeWithText(
                "Tap the player at the bottom to open \"Now playing\". On larger screens it " +
                    "stays open beside the list.",
                substring = true,
            )
            .performScrollTo()
            .assertIsDisplayed()
        compose.onAllNodesWithText("small player", substring = true).assertCountEquals(0)
    }

    /** Tab goes from topic to topic, so that Help is read to its end without a touch. */
    @Test
    fun helpScrollsToItsLastTopicByKeyboard() {
        compose.showSettingsPage(graph, Destination.Help, navigator)
        compose.useKeyboard()
        compose.onNodeWithContentDescription("Back").requestFocus()
        compose.onNodeWithText("Exit").assertIsNotDisplayed()

        val topics = 14
        repeat(topics) {
            compose.onRoot().performKeyInput { pressKey(Key.Tab) }
            compose.waitForIdle()
        }

        compose.onNodeWithText("Exit").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.help_exit)).assertIsDisplayed()
    }

    /**
     * Help reads in the order it shows: each topic's heading, then its text, and nothing after the
     * last. On a window tall enough for the whole page, since what is scrolled out of view has no
     * place on screen to be read in order by.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h3000dp-xhdpi")
    fun helpReadsTopicByTopicInOrder() {
        compose.showSettingsPage(graph, Destination.Help, navigator)

        val topics =
            listOf(
                R.string.help_stations_title to R.string.help_stations,
                R.string.help_favourites_title to R.string.help_favourites,
                R.string.help_now_playing_title to R.string.help_now_playing,
                R.string.help_sleep_timer_title to R.string.help_sleep_timer,
                R.string.help_alarms_title to R.string.help_alarms,
                R.string.help_alarms_missed_title to R.string.help_alarms_missed,
                R.string.help_add_station_title to R.string.help_add_station,
                R.string.help_more_stations_title to R.string.help_more_stations,
                R.string.help_sound_stops_title to R.string.help_sound_stops,
                R.string.help_history_title to R.string.help_history,
                R.string.help_recording_title to R.string.help_recording,
                R.string.help_not_recordable_title to R.string.help_not_recordable,
                R.string.help_backup_title to R.string.help_backup,
                R.string.help_exit_title to R.string.help_exit,
            )
        assertEquals(
            topics.flatMap { (title, text) ->
                listOf("${context.getString(title)} [heading]", context.getString(text))
            },
            readInOrder(),
        )
    }

    /**
     * About reads row by row, in the order it shows, each row one item: first the header, once, as
     * the app's name and version, its icon a picture that says nothing; then the rows, with the
     * headings Debug, Sources and More over theirs. Export debug log comes after the switch while
     * the debug log is on.
     */
    @Test
    fun aboutReadsRowByRowInOrder() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        assertEquals(aboutsRows(debugLog = false), readInOrder())

        link("Debug log").performScrollTo().performClick()

        assertEquals(aboutsRows(debugLog = true), readInOrder())
    }

    /** About's rows as they read, with the [debugLog] on or off. */
    private fun aboutsRows(debugLog: Boolean) =
        listOfNotNull(
            "RadioHz, Version ${builtVersionName()} (${BuildConfig.FLAVOR})",
            "Source code, github.com/celsoazevedo/RadioHz, Opens in browser {click: Open}",
            "Report a problem, Via GitHub issues, Opens in browser {click: Open}",
            "Privacy policy, What leaves the device and what is stored on it, " +
                "Opens in browser {click: Open}",
            "Licence, MIT {click: Read}",
            "Debug [heading]",
            "Debug log, Records what the app does, on this device only. Turning it off " +
                "deletes it. [switch, ${if (debugLog) "on" else "off"}] {click}",
            "Export debug log {click: Save}".takeIf { debugLog },
            "Sources [heading]",
            "Radio Browser, $RADIO_BROWSER_SHOWN_ADDRESS, Opens in browser {click: Open}",
            "Icecast directory, dir.xiph.org, Opens in browser {click: Open}",
            "More [heading]",
            "Open-source licences, Licences for what we use {click: Open}",
        )

    /** After Android ends the app's process, Help comes back scrolled where it was. */
    @Test
    fun helpComesBackWhereItWasAfterTheProcessEnds() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { WithANewViewModelEachTime { HelpScreen(navigator) } }
        compose.onNodeWithText(context.getString(R.string.help_exit)).performScrollTo()
        val place = scrollPlace()

        restoration.emulateSavedInstanceStateRestore()

        assertTrue(place > 0f)
        assertEquals(place, scrollPlace())
    }

    /** About scrolls on a phone held sideways with large text, and comes back where it was too. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi", fontScale = 2f)
    fun aboutComesBackWhereItWasAfterTheProcessEnds() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            WithANewViewModelEachTime {
                AboutScreen(
                    viewModel { AboutViewModel(graph.settings, FakeDocuments(), { "" }) },
                    navigator,
                )
            }
        }
        link("Open-source licences").performScrollTo()
        val place = scrollPlace()

        restoration.emulateSavedInstanceStateRestore()

        assertTrue(place > 0f)
        assertEquals(place, scrollPlace())
    }

    @Test
    fun reportAProblemOpensTheIssueTrackerInTheBrowser() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Report a problem").performScrollTo().performClick()

        assertEquals("https://github.com/celsoazevedo/RadioHz/issues", openedPage())
    }

    /** On a phone with no browser, Report a problem says so, and the page stays as it was. */
    @Test
    fun reportAProblemOnAPhoneWithNoBrowserSaysSo() {
        withNoBrowser()
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Report a problem").performScrollTo().performClick()

        compose.onNodeWithText(NO_BROWSER).assertIsDisplayed()
        compose.onNodeWithText("About").assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    /** On a phone with no browser, Source code says so, and the page stays as it was. */
    @Test
    fun theSourceCodeOnAPhoneWithNoBrowserSaysSo() {
        withNoBrowser()
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Source code").performClick()

        compose.onNodeWithText(NO_BROWSER).assertIsDisplayed()
        compose.onNodeWithText("About").assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    /** What a tap on the row [text] does, as accessibility services get it. */
    private fun clickLabel(text: String): String? =
        link(text)
            .serviceInfo()
            .actionList
            .single { it.id == AccessibilityNodeInfo.ACTION_CLICK }
            .label
            ?.toString()

    /** TalkBack reads what a tap on a row does after the row: "double-tap to open". */
    @Test
    fun aboutsRowsSayWhatATapDoes() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        assertEquals(
            listOf("Open", "Open", "Open", "Read", "Open", "Open", "Open"),
            listOf(
                    "Source code",
                    "Report a problem",
                    "Privacy policy",
                    "Licence",
                    "Radio Browser",
                    "Icecast directory",
                    "Open-source licences",
                )
                .map(::clickLabel),
        )
    }

    @Test
    fun eachLicenceSaysATapReadsIt() {
        compose.showSettingsPage(graph, Destination.Licences, navigator)

        assertEquals(
            listOf("Read", "Read"),
            listOf("Apache License 2.0", BSD_LICENCE_NAME).map(::clickLabel),
        )
    }

    /**
     * A licence the app has no text of, as Google's terms for the play flavour's Google libraries,
     * is among the licence texts by its name and address, says a tap opens it, and opens its terms
     * in the browser (docs/release.md, what a release carries).
     */
    @Test
    fun aLicenceWithoutATextOpensItsTermsInTheBrowser() {
        val list =
            """[{"groupId":"com.google.android.gms","artifactId":"play-services-cast",""" +
                """"version":"23.0.0","unknownLicenses":[{"name":"$SDK_TERMS",""" +
                """"url":"https://developer.android.com/studio/terms.html"}]}]"""
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            navigator,
            licences = { list.byteInputStream() },
        )

        link(SDK_TERMS).assert(hasText("developer.android.com/studio/terms.html"))
        assertEquals("Open", clickLabel(SDK_TERMS))
        compose
            .onNodeWithText("com.google.android.gms:play-services-cast:23.0.0 · $SDK_TERMS")
            .assertIsDisplayed()
        link(SDK_TERMS).performClick()

        assertEquals("https://developer.android.com/studio/terms.html", openedPage())
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    /**
     * About shows the header, the app's name over its version in one item, then its rows, Report a
     * problem saying it goes through GitHub's issues among them, the debug log and the two sources
     * under their headings, and Open-source licences under More. There is no credit row, "Stations
     * from radio-browser.info".
     */
    @Test
    fun aboutShowsTheHeaderLicenceSourceCodeAndSources() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        compose.onNodeWithText("About").assert(isHeading())
        compose
            .onNode(
                hasText("RadioHz") and
                    hasText("Version ${builtVersionName()} (${BuildConfig.FLAVOR})"),
            )
            .assertIsDisplayed()
        compose.onNodeWithText("MIT").assertIsDisplayed()
        compose.onNodeWithText("github.com/celsoazevedo/RadioHz").assertIsDisplayed()
        link("Privacy policy").assertIsDisplayed()
        link("Report a problem").assert(hasText("Via GitHub issues")).assertIsDisplayed()
        compose.onNodeWithText("Debug").assert(isHeading())
        link("Debug log").assertIsDisplayed()
        compose.onNodeWithText("Sources").assert(isHeading())
        link("Radio Browser").assert(hasText(RADIO_BROWSER_SHOWN_ADDRESS)).assertIsDisplayed()
        link("Icecast directory").assert(hasText("dir.xiph.org")).assertIsDisplayed()
        compose.onAllNodesWithText("Stations from", substring = true).assertCountEquals(0)
        compose.onNodeWithText("More").assert(isHeading())
        link("Open-source licences").assert(hasText("Licences for what we use")).assertIsDisplayed()
        compose.assertAccessible()
    }

    /**
     * At 200% on a small phone About's rows show every word: they are what the page is for, so an
     * ellipsis would hide them from all but screen readers.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h4000dp-xhdpi", fontScale = 2f)
    fun aboutShowsEveryWordAtLargeText() {
        graph.settings.debugLog.value = true
        compose.showSettingsPage(graph, Destination.About, navigator)

        assertEquals(emptyList<String>(), ellipsizedTexts())
    }

    /**
     * At 200% on a small phone each library's second line shows its coordinates and licence whole;
     * its name, a row's first line, may stop at two lines.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h4000dp-xhdpi", fontScale = 2f)
    fun eachLibraryShowsItsLicenceAtLargeText() {
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            navigator,
            licences = { context.assets.open(LICENCES_ASSET) },
        )

        assertEquals(emptyList<String>(), ellipsizedTexts().filter { " · " in it })
    }

    @Test
    fun theLicenceOpensItsTextInTheApp() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Licence").performClick()

        assertEquals(listOf(Destination.LicenceText("MIT")), navigator.calls)
    }

    @Test
    fun theSourceCodeOpensInTheBrowser() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Source code").performClick()

        assertEquals("https://github.com/celsoazevedo/RadioHz", openedPage())
    }

    @Test
    fun radioBrowserOpensItsWebsiteInTheBrowser() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Radio Browser").performScrollTo().performClick()

        assertEquals("https://www.radio-browser.info/", openedPage())
    }

    /**
     * The Icecast directory opens its website, with the directory switched on in Sources as with it
     * off, as the other tests have it: About names it whether or not the app uses it.
     */
    @Test
    fun theIcecastDirectoryOpensItsWebsiteInTheBrowser() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Icecast directory").performScrollTo().performClick()

        assertEquals("https://dir.xiph.org/", openedPage())
    }

    /** Privacy policy opens PRIVACY.md, the policy the repository holds, on its website. */
    @Test
    fun thePrivacyPolicyOpensTheRepositorysPolicyInTheBrowser() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Privacy policy").performClick()

        assertEquals("https://github.com/celsoazevedo/RadioHz/blob/main/PRIVACY.md", openedPage())
        assertTrue("no PRIVACY.md in the repository", File(SourceTree.root, "PRIVACY.md").isFile)
    }

    /** On a phone with no browser, Privacy policy says so, and the page stays as it was. */
    @Test
    fun thePrivacyPolicyOnAPhoneWithNoBrowserSaysSo() {
        withNoBrowser()
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Privacy policy").performClick()

        compose.onNodeWithText(NO_BROWSER).assertIsDisplayed()
        compose.onNodeWithText("About").assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun openSourceLicencesOpensItsPageAndBackReturns() {
        compose.showSettingsPage(graph, Destination.About, navigator)

        link("Open-source licences").performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(Destination.Licences, RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun licencesListTheLicenceTextsThenTheLibrariesByName() {
        compose.showSettingsPage(graph, Destination.Licences, navigator)

        compose.onNodeWithText("Open-source licences").assert(isHeading())
        compose.onNodeWithText("Licence texts").assert(isHeading())
        compose.onNodeWithText("Libraries").assert(isHeading())
        assertEquals(
            listOf(
                listOf("Apache License 2.0", "Apache-2.0"),
                listOf(BSD_LICENCE_NAME, "BSD-3-Clause"),
                listOf("Activity", "androidx.activity:activity:1.13.0 · Apache License 2.0"),
                listOf(
                    "kotlinx-coroutines-core",
                    "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0 · Apache License 2.0" +
                        "\nkotlinx.coroutines library. Copyright 2016-2025 JetBrains s.r.o and " +
                        "contributors",
                ),
                // With its notice, a paragraph under the line.
                listOf(
                    "Preferences External Protobuf",
                    "androidx.datastore:datastore-preferences-external-protobuf:1.3.0 · " +
                        BSD_LICENCE_NAME +
                        "\nIncludes Protocol Buffers. Copyright 2008 Google Inc. All rights " +
                        "reserved.",
                ),
            ),
            rows(),
        )
        compose.assertAccessible()
    }

    /**
     * The build resolves one version of each library, but a list with a library in two versions
     * still shows both: each row is known by its library's coordinates and version.
     */
    @Test
    fun aLibraryInTwoVersionsShowsARowForEach() {
        val apache = """[{"identifier": "Apache-2.0", "name": "Apache License 2.0"}]"""
        val twice =
            """[{"groupId": "g", "artifactId": "a", "version": "1", "spdxLicenses": $apache},
                {"groupId": "g", "artifactId": "a", "version": "2", "spdxLicenses": $apache}]"""
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            navigator,
            licences = { twice.byteInputStream() },
        )

        compose.onNodeWithText("g:a:1 · Apache License 2.0").assertIsDisplayed()
        compose.onNodeWithText("g:a:2 · Apache License 2.0").assertIsDisplayed()
    }

    @Test
    fun eachLicenceOpensItsText() {
        compose.showSettingsPage(graph, Destination.Licences, navigator)

        link("Apache License 2.0").performClick()
        link(BSD_LICENCE_NAME).performClick()

        assertEquals(
            listOf(Destination.LicenceText("Apache-2.0"), Destination.LicenceText("BSD-3-Clause")),
            navigator.calls,
        )
    }

    @Test
    fun aLicenceTextShowsItsParagraphsUnderItsIdentifier() {
        compose.showSettingsPage(graph, Destination.LicenceText("Apache-2.0"), navigator)

        compose.onNodeWithText("Apache-2.0").assert(isHeading())
        SAMPLE_LICENCE_PARAGRAPHS.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
        compose.assertAccessible()
    }

    @Test
    fun aLicenceTextThatCannotBeReadShowsAnErrorAndRetry() {
        var text: String? = null
        compose.showSettingsPage(
            graph,
            Destination.LicenceText("Apache-2.0"),
            navigator,
            licenceText = { text?.byteInputStream() ?: throw FileNotFoundException() },
        )

        compose.onNodeWithText("Could not read the licence").assertIsDisplayed()
        compose.assertAccessible()

        text = SAMPLE_LICENCE
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText(SAMPLE_LICENCE_PARAGRAPHS.last()).assertIsDisplayed()
    }

    /** An empty text is as unreadable as a missing one, but reading it again would not help. */
    @Test
    fun anEmptyLicenceTextShowsTheErrorWithoutRetry() {
        compose.showSettingsPage(
            graph,
            Destination.LicenceText("Apache-2.0"),
            navigator,
            licenceText = { " \n\n ".byteInputStream() },
        )

        compose.onNodeWithText("Could not read the licence").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun aLicenceTextShowsLoadingWhileRead() {
        // A dispatcher nothing runs, so the text is never read.
        compose.showSettingsPage(
            graph,
            Destination.LicenceText("Apache-2.0"),
            navigator,
            io = StandardTestDispatcher(),
        )

        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun licencesThatCannotBeReadShowAnErrorAndRetry() {
        var text: String? = null
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            navigator,
            licences = { text?.byteInputStream() ?: throw FileNotFoundException() },
        )

        compose.onNodeWithText("Could not read the list of libraries").assertIsDisplayed()
        compose.assertAccessible()

        text = SAMPLE_LIBRARIES
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("Activity").assertIsDisplayed()
    }

    @Test
    fun aListWithNoLibrariesSaysSo() {
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            navigator,
            licences = { "[]".byteInputStream() },
        )

        compose.onNodeWithText("No libraries are listed").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun licencesShowLoadingWhileRead() {
        // A dispatcher nothing runs, so the list is never read.
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            navigator,
            io = StandardTestDispatcher(),
        )

        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
        compose.assertAccessible()
    }

    /** The build bundles the list where the page reads it, in the shape it reads. */
    @Test
    fun theBuildBundlesTheListOfLibraries() {
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            navigator,
            licences = { context.assets.open(LICENCES_ASSET) },
        )

        compose.onNodeWithText("Activity").assertIsDisplayed()
        compose.onNodeWithText("androidx.activity:activity:", substring = true).assertIsDisplayed()
    }

    private companion object {
        const val NO_BROWSER = "This device has no app for opening web pages"

        /** The name of Google's terms in the metadata of its libraries. */
        const val SDK_TERMS = "Android Software Development Kit License"
    }
}
