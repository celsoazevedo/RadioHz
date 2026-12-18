package com.celsoazevedo.radiohz.ui.player

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.offersPause
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.songTitle
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing at its edges (docs/features/player.md, window sizes; docs/design-system.md, text
 * length and adaptive layout): on every window it is drawn in, at 100% and 200% text, in the
 * pseudo-locales and right to left, with each state and with the longest and oddest text the data
 * allows (docs/data.md, caps). In each, no text is cut off, no word is broken, the page passes the
 * accessibility checks, and every control can be scrolled to and seen. Each test reports every case
 * that fails, not only the first.
 *
 * The page is drawn alone, in the room the frame gives it: a phone's whole window; beside the 96 dp
 * rail on short and medium windows; the whole window on a tabletop, where the frame shows no
 * navigation; and the pane as the frame draws it, 384 dp wide.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi")
class NowPlayingEdgesTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()
    private val context = ApplicationProvider.getApplicationContext<Application>()

    // Compact phones

    @Test @Config(qualifiers = "en-rGB-w320dp-h568dp-xhdpi") fun aPhone320By568() = checkEveryCase()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h568dp-xhdpi", fontScale = 2f)
    fun aPhone320By568AtLargeText() = checkEveryCase()

    @Test fun aPhone360By640() = checkEveryCase()

    @Test @Config(fontScale = 2f) fun aPhone360By640AtLargeText() = checkEveryCase()

    // Phones held sideways: the window less the 96 dp rail

    @Test
    @Config(qualifiers = "en-rGB-w544dp-h360dp-xhdpi")
    fun aPhoneHeldSideways640By360() = checkEveryCase(SIDEWAYS)

    @Test
    @Config(qualifiers = "en-rGB-w544dp-h360dp-xhdpi", fontScale = 2f)
    fun aPhoneHeldSideways640By360AtLargeText() = checkEveryCase(SIDEWAYS)

    @Test
    @Config(qualifiers = "en-rGB-w819dp-h412dp-xhdpi")
    fun aPhoneHeldSideways915By412() = checkEveryCase(SIDEWAYS_WIDE)

    @Test
    @Config(qualifiers = "en-rGB-w819dp-h412dp-xhdpi", fontScale = 2f)
    fun aPhoneHeldSideways915By412AtLargeText() = checkEveryCase(SIDEWAYS_WIDE)

    // The tabletop posture: the whole window

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
    fun aTabletopPhone() = checkEveryCase(TABLETOP)

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
    fun aTabletopPhoneAtLargeText() = checkEveryCase(TABLETOP)

    @Test
    @Config(qualifiers = "en-rGB-w673dp-h841dp-xhdpi")
    fun aTabletopFoldable() = checkEveryCase(TABLETOP_MEDIUM)

    @Test
    @Config(qualifiers = "en-rGB-w673dp-h841dp-xhdpi", fontScale = 2f)
    fun aTabletopFoldableAtLargeText() = checkEveryCase(TABLETOP_MEDIUM)

    // The pane, 384 dp wide in a window of 1,200 by 800 dp

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp-xhdpi")
    fun thePane() = checkEveryCase(LARGE, pane = true)

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp-xhdpi", fontScale = 2f)
    fun thePaneAtLargeText() = checkEveryCase(LARGE, pane = true)

    // The centred column, beside the rail, in the shortest window that is not short (480 dp)

    @Test
    @Config(qualifiers = "en-rGB-w504dp-h480dp-xhdpi")
    fun theCentredColumnAt600() = checkEveryCase(MEDIUM)

    @Test
    @Config(qualifiers = "en-rGB-w504dp-h480dp-xhdpi", fontScale = 2f)
    fun theCentredColumnAt600AtLargeText() = checkEveryCase(MEDIUM)

    @Test
    @Config(qualifiers = "en-rGB-w744dp-h480dp-xhdpi")
    fun theCentredColumnAt840() = checkEveryCase(EXPANDED)

    @Test
    @Config(qualifiers = "en-rGB-w744dp-h480dp-xhdpi", fontScale = 2f)
    fun theCentredColumnAt840AtLargeText() = checkEveryCase(EXPANDED)

    // Pseudo-locales and right to left

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xhdpi")
    fun longAccentedText() = checkEveryCase()

    @Test
    @Config(qualifiers = "en-rXA-w320dp-h568dp-xhdpi", fontScale = 2f)
    fun longAccentedTextOnTheSmallestPhoneAtLargeText() = checkEveryCase()

    @Test
    @Config(qualifiers = "en-rXA-w544dp-h360dp-xhdpi")
    fun longAccentedTextHeldSideways() = checkEveryCase(SIDEWAYS)

    @Test
    @Config(qualifiers = "en-rXA-w411dp-h891dp-xhdpi")
    fun longAccentedTextOnATabletop() = checkEveryCase(TABLETOP)

    @Test
    @Config(qualifiers = "en-rXA-w1200dp-h800dp-xhdpi")
    fun longAccentedTextInThePane() = checkEveryCase(LARGE, pane = true)

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp-xhdpi")
    fun pseudoRightToLeft() = checkEveryCase()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w320dp-h568dp-xhdpi", fontScale = 2f)
    fun pseudoRightToLeftOnTheSmallestPhoneAtLargeText() = checkEveryCase()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w544dp-h360dp-xhdpi")
    fun pseudoRightToLeftHeldSideways() = checkEveryCase(SIDEWAYS)

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w411dp-h891dp-xhdpi")
    fun pseudoRightToLeftOnATabletop() = checkEveryCase(TABLETOP)

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w1200dp-h800dp-xhdpi")
    fun pseudoRightToLeftInThePane() = checkEveryCase(LARGE, pane = true)

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w360dp-h640dp-xhdpi")
    fun plainRightToLeft() = checkEveryCase()

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun plainRightToLeftAtLargeText() = checkEveryCase()

    // A page scrolled a little

    /**
     * Scrolled a little, the close button's 40 dp layout is whole, but the top of its 48 dp touch
     * bounds is cut by the scrolling part's edge; scrolling brings it back, so it should be
     * measured where scrolling brings it (docs/testing.md, the app's own accessibility assertions).
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h440dp-xhdpi", fontScale = 2f)
    fun aPageScrolledALittleKeepsItsTopBarsTargets() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Error)
        compose.showNowPlaying(graph)
        scrollEachPart(6f)

        compose.assertAccessible()
    }

    // What mirrors right to left

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
    fun leftToRight() {
        val sides = sides()
        assertEquals("$sides", listOf("Record", "Pause", "sleep timer"), sides.controls)
        assertTrue("$sides", !sides.closeOnTheRight && sides.menuOnTheRight)
        assertTrue("$sides", !sides.heartLeftOfTheName)
    }

    /**
     * Right to left the controls' row mirrors, as a row of buttons does: none of them moves through
     * time, as the media controls Material keeps left to right do (back, forward, a position). The
     * top bar and the heart mirror too.
     */
    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w411dp-h891dp-xhdpi")
    fun rightToLeftMirrors() {
        val sides = sides()
        assertEquals("$sides", listOf("sleep timer", "Pause", "Record"), sides.controls)
        assertTrue("$sides", sides.closeOnTheRight && !sides.menuOnTheRight)
        assertTrue("$sides", sides.heartLeftOfTheName)
    }

    /** A state to show, and whether its text puts spaces between words, as the word check needs. */
    private class Case(
        val name: String,
        val state: PlayerState,
        val progress: PlayerProgress = PlayerProgress(),
        val spacedWords: Boolean = true,
    )

    /** Every state, then the longest and oddest text, each with every control showing. */
    private fun everyCase(): List<Case> {
        val playing = SampleData.playing
        val busy = SampleData.recording.copy(sleepTimerSet = true)
        val busyProgress = SampleData.recordingProgress.copy(sleepTimerLeft = LONG_TIMER)
        fun busy(name: String, station: Station, song: Song?, spacedWords: Boolean = true) =
            Case(
                name,
                busy.copy(
                    item = PlayerItem.LiveStation(station),
                    song = song?.let(SongState::Known) ?: SongState.None,
                ),
                busyProgress,
                spacedWords,
            )
        val harbour = SampleData.harbourJazz
        return listOf(
            Case("playing", playing),
            Case("the error", playing.copy(status = PlayerStatus.Error)),
            Case("recording", SampleData.recording, SampleData.recordingProgress),
            Case(
                "the sleep timer at 29:59",
                playing.copy(sleepTimerSet = true),
                PlayerProgress(sleepTimerLeft = SHORT_TIMER),
            ),
            Case(
                "the sleep timer at 1:29:59",
                playing.copy(sleepTimerSet = true),
                PlayerProgress(sleepTimerLeft = LONG_TIMER),
            ),
            Case("a saved recording", SampleData.playingRecording),
            Case(
                "a saved recording that cannot be played",
                SampleData.playingRecording.copy(status = PlayerStatus.Error),
            ),
            Case(
                "a format that cannot be recorded",
                playing.copy(recording = RecordingState.UnsupportedFormat),
            ),
            busy("the longest name and song", LONGEST_STATION, LONGEST_SONG),
            Case(
                "the longest name and song, in error",
                busy.copy(
                    item = PlayerItem.LiveStation(LONGEST_STATION),
                    song = SongState.Known(LONGEST_SONG),
                    status = PlayerStatus.Error,
                ),
                busyProgress,
            ),
            Case(
                "the longest name and song, in a format that cannot be recorded",
                busy.copy(
                    item = PlayerItem.LiveStation(LONGEST_STATION),
                    song = SongState.Known(LONGEST_SONG),
                    recording = RecordingState.UnsupportedFormat,
                ),
                busyProgress,
            ),
            Case(
                "a saved recording of the longest name",
                SampleData.playingRecording.copy(
                    item =
                        PlayerItem.SavedRecording(
                            SampleData.recordingAac.copy(station = LONGEST_STATION),
                        ),
                ),
            ),
            busy(
                "Arabic",
                station("إذاعة الأغاني العربية الكلاسيكية من القاهرة", "EG"),
                song("أم كلثوم", "أنت عمري"),
            ),
            busy(
                "Hebrew",
                station("רדיו המוזיקה הישראלית של תל אביב", "IL"),
                song("אריק איינשטיין", "אני ואתה"),
            ),
            busy(
                "Chinese",
                station("中央人民广播电台中国之声", "CN"),
                song("周杰伦", "晴天"),
                spacedWords = false,
            ),
            busy(
                "Thai",
                station("สถานีวิทยุกระจายเสียงแห่งประเทศไทย", "TH"),
                song("ธงไชย แมคอินไตย์", "คู่กัด"),
                spacedWords = false,
            ),
            busy(
                "Devanagari",
                station("आकाशवाणी विविध भारती राष्ट्रीय सेवा", "IN"),
                song("लता मंगेशकर", "लग जा गले"),
            ),
            busy(
                "mixed direction",
                station("Radio Sawa راديو سوا 99.5 FM", "LB"),
                song("Amr Diab", "تملي معاك"),
            ),
            busy(
                "a song with no artist",
                harbour,
                Song("Station identification and evening news headlines", null, null),
            ),
            busy(
                "a song with only an artist",
                harbour,
                Song("Blue Pier Quartet", "Blue Pier Quartet", null),
            ),
            busy(
                "no place and no format",
                harbour.copy(state = "", countryCode = "", codec = "", bitrate = 0),
                song("Blue Pier Quartet", "Low Tide"),
            ),
            busy(
                "the longest place and format line",
                harbour.copy(
                    state = LONGEST_PLACE,
                    countryCode = "CA",
                    codec = LONGEST_CODEC,
                    bitrate = Int.MAX_VALUE,
                ),
                song("Blue Pier Quartet", "Low Tide"),
            ),
        )
    }

    /** What each case lacks, so that one test reports every case. */
    private val problems = mutableListOf<String>()

    /** Shows the page in [layout], or the pane, and checks every case in it. */
    private fun checkEveryCase(layout: WindowLayout = WindowLayout(), pane: Boolean = false) {
        graph.player.state.value = SampleData.playing
        compose.showNowPlaying(graph, layout = layout, pane = pane)
        everyCase().forEach { check(it, pane) }
        if (problems.isNotEmpty()) {
            throw AssertionError(
                "${problems.size} problems:\n" + problems.joinToString("\n") { "- $it" },
            )
        }
    }

    private fun check(case: Case, pane: Boolean) {
        graph.player.state.value = case.state
        graph.player.progress.value = case.progress
        compose.waitForIdle()
        // Each case is judged at rest, scrolled to its top, not where the last one left it.
        scrollEachPart(-100_000f)
        fun check(what: String, assertion: () -> Unit) {
            try {
                assertion()
            } catch (e: AssertionError) {
                problems += "${case.name}, $what: ${e.message}"
            } catch (e: IllegalStateException) {
                problems += "${case.name}, $what: $e"
            }
        }
        check("text cut off") { compose.assertNoTextCutOff() }
        if (case.spacedWords) check("word broken") { compose.assertNoWordBroken() }
        check("accessible") { compose.assertAccessible() }
        controls(case, pane).forEach { (name, matcher) ->
            check("reaching $name") { reach(matcher) }
        }
    }

    /** Each control the case shows, by what a screen reader reads. */
    private fun controls(case: Case, pane: Boolean): List<Pair<String, SemanticsMatcher>> {
        val state = case.state
        val live = (state.item as? PlayerItem.LiveStation)?.station
        return buildList {
            if (!pane) add("close" to label(R.string.player_close))
            add("the menu" to label(R.string.player_more_options))
            if (live != null) {
                add(
                    "the heart" to
                        (label(R.string.add_to_favourites) or
                            label(R.string.remove_from_favourites)),
                )
                (state.song as? SongState.Known)?.let {
                    add("the song row" to (hasClickAction() and hasText(songTitle(it.song))))
                }
                add("the sleep timer" to sleepTimer(state, case.progress))
            }
            add(
                "Play or Pause" to
                    label(if (state.status.offersPause) R.string.pause else R.string.play),
            )
            if (live != null) {
                val stop = state.recording == RecordingState.InProgress
                add(
                    "Record or Stop" to
                        label(if (stop) R.string.stop_recording else R.string.player_record),
                )
                if (state.status == PlayerStatus.Error) {
                    val name = isolated(live.name, context.resources.configuration.locales[0])
                    add("Retry" to hasContentDescription(text(R.string.retry_named, name)))
                }
            }
        }
    }

    /** Scrolls each part that scrolls vertically by [dp], as far as it goes. */
    private fun scrollEachPart(dp: Float) {
        val density = density()
        compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNodes()
            .map { it.id }
            .forEach { id ->
                compose.onNode(SemanticsMatcher("node $id") { it.id == id }).performSemanticsAction(
                    SemanticsActions.ScrollBy,
                ) { scroll ->
                    scroll(0f, dp * density).let {}
                }
            }
        compose.waitForIdle()
    }

    /**
     * Scrolls the node [matcher] finds into view, where it is in a scrolling parent, and sees it.
     */
    private fun reach(matcher: SemanticsMatcher) {
        val node = compose.onNode(matcher)
        val scrolls =
            generateSequence(node.fetchSemanticsNode().parent) { it.parent }
                .any { SemanticsActions.ScrollBy in it.config }
        if (scrolls) node.performScrollTo()
        node.assertIsDisplayed()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun label(@StringRes id: Int) = hasContentDescription(text(id))

    private fun sleepTimer(state: PlayerState, progress: PlayerProgress): SemanticsMatcher =
        if (state.sleepTimerSet) {
            val locale = context.resources.configuration.locales[0]
            hasContentDescription(
                text(
                    R.string.player_sleep_timer_left,
                    formatClock(progress.sleepTimerLeft, locale),
                ),
            )
        } else {
            label(R.string.player_sleep_timer)
        }

    private fun density(): Float = compose.onRoot().fetchSemanticsNode().layoutInfo.density.density

    /** The bounds of the node [matcher] finds, in the root. */
    private fun bounds(matcher: SemanticsMatcher): Rect =
        bounds(compose.onNode(matcher).fetchSemanticsNode())

    private fun bounds(node: SemanticsNode): Rect = Rect(node.positionInRoot, node.size.toSize())

    /** Where the parts sit, left to right, with Harbour Jazz playing and the sleep timer set. */
    private data class Sides(
        val controls: List<String>,
        val closeOnTheRight: Boolean,
        val menuOnTheRight: Boolean,
        val heartLeftOfTheName: Boolean,
    )

    private fun sides(): Sides {
        graph.player.state.value = SampleData.playing.copy(sleepTimerSet = true)
        graph.player.progress.value = PlayerProgress(sleepTimerLeft = SHORT_TIMER)
        compose.showNowPlaying(graph)
        val middle = bounds(compose.onRoot().fetchSemanticsNode()).center.x
        val heart = bounds(label(R.string.remove_from_favourites))
        return Sides(
            controls =
                listOf(
                        "sleep timer" to
                            sleepTimer(graph.player.state.value, graph.player.progress.value),
                        "Pause" to label(R.string.pause),
                        "Record" to label(R.string.player_record),
                    )
                    .sortedBy { bounds(it.second).center.x }
                    .map { it.first },
            closeOnTheRight = bounds(label(R.string.player_close)).center.x > middle,
            menuOnTheRight = bounds(label(R.string.player_more_options)).center.x > middle,
            heartLeftOfTheName = heart.center.x < bounds(hasText("Harbour Jazz")).center.x,
        )
    }

    private companion object {
        val SHORT_TIMER: Duration = 29.minutes + 59.seconds
        val LONG_TIMER: Duration = 1.hours + 29.minutes + 59.seconds

        val SIDEWAYS = WindowLayout(width = WidthClass.Medium, short = true)
        val SIDEWAYS_WIDE = WindowLayout(width = WidthClass.Expanded, short = true)
        val TABLETOP = WindowLayout(tabletop = true)
        val TABLETOP_MEDIUM = WindowLayout(width = WidthClass.Medium, tabletop = true)
        val LARGE = WindowLayout(width = WidthClass.Expanded, large = true)
        val MEDIUM = WindowLayout(width = WidthClass.Medium)
        val EXPANDED = WindowLayout(width = WidthClass.Expanded)

        /** [words] repeated to exactly [length] characters, ending in a letter. */
        fun fill(words: String, length: Int): String {
            val text = "$words ".repeat(length / words.length + 2).take(length)
            return if (text.last() == ' ') text.dropLast(1) + "s" else text
        }

        /** A station name at its cap of 400 characters (docs/data.md, caps). */
        val LONGEST_STATION =
            SampleData.harbourJazz.copy(
                id = "0a1b2c3d-0000-4000-8000-0000000000e1",
                name =
                    fill(
                        "The Northern Valleys Community Broadcasting Association Evening Service",
                        400,
                    ),
                favicon = "",
            )

        /** Song information at its cap of 500 characters, split into artist and title. */
        val LONGEST_SONG: Song =
            fill("Orquestra Sinfónica e Coro do Conservatório Nacional", 200).let { artist ->
                val title = fill("Variations on a Theme for the Late Listeners of the Valleys", 297)
                Song("$artist - $title", artist, title)
            }

        /** A `state` at its cap of 100 characters. */
        val LONGEST_PLACE =
            fill("Région Autonome des Montagnes du Nord et des Vallées Orientales", 100)

        /** A format at its cap of 32 characters. */
        const val LONGEST_CODEC = "OGG VORBIS LOW COMPLEXITY STEREO"

        fun station(name: String, countryCode: String) =
            SampleData.harbourJazz.copy(
                id =
                    "0a1b2c3d-0000-4000-8000-0000000000${(name.length % 100).toString().padStart(2, '0')}",
                name = name,
                favicon = "",
                state = "",
                countryCode = countryCode,
            )

        fun song(artist: String, title: String) = Song("$artist - $title", artist, title)
    }
}
