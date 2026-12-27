package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import android.icu.text.ListFormatter
import android.os.Looper
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.AppShown
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import java.time.Duration
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * About › Open-source licences with the list the build bundles, and About › A licence's text with
 * the texts the app carries (docs/features/settings-and-menu.md): long data, right to left, the
 * keyboard, and coming back after Android ends the app's process.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class LicencePagesTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val list = { context.assets.open(LICENCES_ASSET) }

    private fun text(licence: String) = { context.assets.open(licenceTextAsset(licence)) }

    /** The longest text the app carries, in the paragraphs its page shows. */
    private val longest = paragraphsOf(text(LONGEST)().use { it.reader().readText() })

    /** The texts in the list, each node's own, in order: a row's lines, a paragraph. */
    private fun shownInTheList(): List<List<String>> =
        compose
            .onAllNodes(
                hasAnyAncestor(hasScrollToIndexAction()) and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            )
            .fetchSemanticsNodes()
            .map { node -> node.config[SemanticsProperties.Text].map { it.text } }

    private fun scrollPlace(): Float =
        compose
            .onNode(hasScrollToIndexAction())
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()

    private fun textLayout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            assertTrue(it(results))
        }
        return results.single()
    }

    /**
     * Every library the build bundles reads as one row, its name then its coordinates, version and
     * licences, and its notices, from the top of the list to its end, which scrolls clear of the
     * header. The licence texts include the notices' licences.
     */
    @Test
    fun everyLibraryInTheBundledListReadsAsOneRowToTheEnd() {
        val libraries = readLibraries(list())
        val names = ListFormatter.getInstance(Locale.UK)
        val expected =
            libraries.spdxLicences().map { listOf(it.name, it.identifier) } +
                libraries.linkedLicences().map {
                    listOf(it.name.orEmpty(), it.url.orEmpty().removePrefix("https://"))
                } +
                libraries.map {
                    listOf(
                        it.shownName,
                        "${it.groupId}:${it.artifactId}:${it.version} · " +
                            names.format(it.licenceNames) +
                            it.notices.joinToString("") { notice ->
                                "\n${context.getString(notice)}"
                            },
                    )
                }
        compose.showSettingsPage(graph, Destination.Licences, licences = list)

        compose.assertScrollsClear(hasTestTag(Destination.Licences.toString()))
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        val rows = linkedSetOf<List<String>>()
        do {
            val place = scrollPlace()
            rows += shownInTheList().filter { it.size == 2 }
            compose.onNode(hasScrollToIndexAction()).performSemanticsAction(
                SemanticsActions.ScrollBy,
            ) {
                assertTrue(it(0f, VIEWPORT_STEP))
            }
        } while (scrollPlace() > place)
        rows += shownInTheList().filter { it.size == 2 }

        assertTrue("the bundled list has ${libraries.size} libraries", libraries.size > 200)
        assertEquals(NOTICES.size, libraries.sumOf { it.notices.size })
        assertTrue(
            "MPL-2.0 is not among the licence texts",
            listOf("Mozilla Public License 2.0", "MPL-2.0") in rows,
        )
        assertEquals(expected, rows.toList())
    }

    /** The longest text is laid out only as far as it shows: a screen of its paragraphs. */
    @Test
    fun theLongestTextComposesOnlyTheParagraphsOnScreen() {
        compose.showSettingsPage(
            graph,
            Destination.LicenceText(LONGEST),
            licenceText = text(LONGEST),
        )

        val composed = shownInTheList()
        assertEquals(longest.take(composed.size), composed.map { it.single() })
        assertTrue("${composed.size} of ${longest.size} paragraphs composed", composed.size < 25)
        assertTrue(longest.size > 50)
    }

    /**
     * Licence texts are English: in a right-to-left page each paragraph, and the title, stays left
     * to right and starts at the left, even one with no letter to take its direction from.
     */
    @Test
    @Config(qualifiers = "ar-rXB-w411dp-h891dp-xhdpi")
    fun aLicenceTextStaysLeftToRightInARightToLeftPage() {
        val paragraphs = listOf("1. Definitions.", "* * *", "(a) The end.")
        compose.showSettingsPage(
            graph,
            Destination.LicenceText(APP_LICENCE),
            licenceText = { paragraphs.joinToString("\n\n").byteInputStream() },
        )

        (listOf(APP_LICENCE) + paragraphs).forEach {
            assertEquals(it, ResolvedTextDirection.Ltr, textLayout(it).getParagraphDirection(0))
        }
        paragraphs.forEach { assertEquals(it, 0f, textLayout(it).getLineLeft(0)) }
    }

    /**
     * The title, a licence's identifier, stands beside the back button in a right-to-left page, at
     * the start of the header, as every other title does.
     */
    @Test
    @Config(qualifiers = "ar-rXB-w411dp-h891dp-xhdpi")
    fun theTitleStandsBesideTheBackButtonInARightToLeftPage() {
        compose.showSettingsPage(graph, Destination.LicenceText(APP_LICENCE))

        val title = compose.onNodeWithText(APP_LICENCE).fetchSemanticsNode().boundsInRoot
        val back =
            compose
                .onNodeWithContentDescription(context.getString(R.string.back))
                .fetchSemanticsNode()
                .boundsInRoot
        val gap = back.left - title.left - textLayout(APP_LICENCE).getLineRight(0)
        assertTrue("$gap px between the title and the back button", gap < 24f * 2)
    }

    /**
     * At 200% on a small phone the app licence's last paragraph is taller than the list, so its end
     * shows at the bottom of the list and its start is clipped at the top, as scrolling leaves it.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun aParagraphTallerThanTheListScrollsClearToItsEnd() {
        compose.showSettingsPage(
            graph,
            Destination.LicenceText(APP_LICENCE),
            licenceText = text(APP_LICENCE),
        )

        compose.assertScrollsClear(hasTestTag(Destination.LicenceText(APP_LICENCE).toString()))
    }

    /**
     * With a keyboard, Tab and the arrow keys move from paragraph to paragraph, and Page Down
     * scrolls the text a screen at a time. Compose's lists scroll by key only from inside, so the
     * paragraphs take focus.
     */
    @Test
    fun theKeyboardMovesThroughALicenceTextAndScrollsIt() {
        compose.showSettingsPage(
            graph,
            Destination.LicenceText(LONGEST),
            licenceText = text(LONGEST),
        )
        compose.useKeyboard()
        compose.onNodeWithContentDescription("Back").assertIsFocused()

        compose.onRoot().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText(longest[0]).assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText(longest[1]).assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.PageDown) }
        compose.waitForIdle()

        assertTrue("scrolled to ${scrollPlace()}", scrollPlace() > 0f)
    }

    /**
     * After Android ends the app's process, a licence's text comes back where it was read, though
     * the page reads it again first.
     */
    @Test
    fun aLicenceTextComesBackWhereItWasAfterTheProcessEnds() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            WithANewViewModelEachTime {
                LicenceTextScreen(
                    LONGEST,
                    viewModel { ReadingViewModel({ readParagraphs(text(LONGEST)()) }, TEST_IO) },
                    RecordingNavigator(),
                )
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        val place = scrollPlace()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText(longest[40]).assertExists()
        assertEquals(place, scrollPlace())
    }

    @Test
    fun theLicencesComeBackWhereTheyWereAfterTheProcessEnds() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            WithANewViewModelEachTime {
                LicencesScreen(
                    viewModel { ReadingViewModel({ readLibraries(list()) }, TEST_IO) },
                    RecordingNavigator(),
                )
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(100)
        val place = scrollPlace()

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(place, scrollPlace())
    }

    /**
     * Licences, back from a licence's text however long after, shows the list it showed without
     * reading it again, and so without passing through Loading (docs/architecture.md, screens and
     * view models): while the text shows, Licences is not composed, and its state is read while the
     * app is shown.
     */
    @Test
    fun theLicencesComeBackFromALicenceTextWithoutReadingTheListAgain() {
        var reads = 0
        val model =
            ReadingViewModel(
                {
                    reads++
                    readLibraries(list())
                },
                TEST_IO,
            )
        var textOnTop by mutableStateOf(false)
        compose.setContent {
            AppShown()
            WithANewViewModelEachTime {
                if (!textOnTop) LicencesScreen(model, RecordingNavigator())
            }
        }
        compose.waitForIdle()
        assertEquals(1, reads)

        textOnTop = true
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AWAY_MILLIS))
        textOnTop = false
        compose.waitForIdle()

        assertEquals("Licences read its list again when it came back", 1, reads)
    }

    private companion object {
        /** About a screen's height, in pixels at xhdpi, so that no row is passed over unread. */
        const val VIEWPORT_STEP = 1_000f

        /** Longer than a page's state is read once nothing shows it (5 seconds). */
        const val AWAY_MILLIS = 6_000L

        /** The longest text the app carries, with the most paragraphs. */
        const val LONGEST = "MPL-2.0"
    }
}

/**
 * Shows [content] in the app's theme with view models of its own, which are made again each time it
 * is composed again, as after Android ends the process and the page is restored, and a snackbar
 * host, as the frame provides.
 */
@Composable
internal fun WithANewViewModelEachTime(content: @Composable () -> Unit) {
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    CompositionLocalProvider(
        LocalViewModelStoreOwner provides owner,
        LocalSnackbarHostState provides remember { SnackbarHostState() },
    ) {
        RadioHzTheme(mode = Mode.Light) { content() }
    }
}
