package com.celsoazevedo.radiohz.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The sleep timer's sheet keeps the motion rules (docs/design-system.md, the changes): the sheet
 * opening over Now playing, which stays still; After and At a time swapping, and the sheet's two
 * states, by fade-through in the sheet's room, which does not change, so that nothing moves; a
 * length chosen, its tile and the one left changing colour in place and the line under the tiles
 * fading through; Custom's window opening over it; and the time left counting down in place. The
 * player is paused, so that its playing line, which moves by itself, is still.
 * [SleepTimerSheetMotionTest] checks each with the motion check, which holds the sheet's nodes and
 * the page's pixels; [SleepTimerSheetMotionWithoutAnimationsTest] checks that each is instant with
 * animations removed, but the sheet opening, which is Material's and takes its frames to place
 * itself.
 */
abstract class SleepTimerSheetWalks {
    protected abstract val compose: AndroidComposeTestRule<*, ComponentActivity>

    /**
     * Runs [change] and checks it against [rule], with the motion check; or, with animations
     * removed, checks that the screen is as it settles three frames after it.
     */
    protected abstract fun check(rule: MotionRule, change: () -> Unit)

    /** Runs [change], Material's sheet opening, and checks it as [check] does where it can. */
    protected open fun checkOpening(rule: MotionRule, change: () -> Unit) = check(rule, change)

    private val graph = TestAppGraph().withSampleData()

    /** Checks [change], named [what] in a failure, the sheet opening if [opening]. */
    private fun walk(
        what: String,
        rule: MotionRule,
        opening: Boolean = false,
        change: () -> Unit,
    ) {
        try {
            (if (opening) ::checkOpening else ::check)(rule) {
                change()
                compose.waitForIdle()
            }
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    /** Shows the page, paused, with the timer [set] or not. */
    private fun show(set: Boolean = false) {
        graph.player.state.value =
            SampleData.playing.copy(status = PlayerStatus.Paused, sleepTimerSet = set)
        graph.player.progress.value =
            PlayerProgress(sleepTimerLeft = if (set) 29.minutes + 59.seconds else 0.seconds)
        compose.showNowPlaying(graph)
        compose.waitForIdle()
    }

    private fun openSheet() {
        tapButton()
        compose.waitForIdle()
    }

    private fun tapButton() =
        compose.onNodeWithContentDescription("Sleep timer", substring = true).performClick()

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun theSheetOpensOverThePageWhichStaysStill() {
        show()

        walk("Opening", MotionRule(OPEN_MILLIS), opening = true) { tapButton() }
    }

    @Test
    fun runningTheSheetOpensOverThePageWhichStaysStill() {
        show(set = true)

        walk("Opening", MotionRule(OPEN_MILLIS), opening = true) { tapButton() }
    }

    @Test
    fun theWaysSwapByFadeThroughInPlace() {
        show()
        openSheet()

        walk("At a time", MotionRule(SWAP_MILLIS)) { tap("At a time") }
        walk("After", MotionRule(SWAP_MILLIS)) { tap("After") }
    }

    @Test
    fun aLengthChosenChangesColourInPlaceAndMovesNothing() {
        show()
        openSheet()

        walk("45 min", MotionRule(CHOICE_MILLIS)) { tap("45m") }
        walk("2 h", MotionRule(CHOICE_MILLIS)) { tap("2h") }
    }

    @Test
    fun customsWindowOpensOverTheSheet() {
        show()
        openSheet()

        walk("Custom", MotionRule(AT_ONCE)) { tap("Custom length") }
    }

    @Test
    fun theTimeLeftCountsDownInPlace() {
        show(set = true)
        openSheet()

        walk("A second", MotionRule(AT_ONCE)) {
            graph.player.progress.value = PlayerProgress(sleepTimerLeft = 29.minutes + 58.seconds)
        }
        walk("A minute", MotionRule(AT_ONCE)) {
            graph.player.progress.value = PlayerProgress(sleepTimerLeft = 29.minutes)
        }
        walk("An hour", MotionRule(AT_ONCE)) {
            graph.player.progress.value = PlayerProgress(sleepTimerLeft = 59.minutes + 59.seconds)
        }
    }

    @Test
    fun changeSwapsTheStatesByFadeThrough() {
        show(set = true)
        openSheet()

        walk("Change", MotionRule(SWAP_MILLIS)) { tap("Change") }
    }

    @Test
    fun theTimerEndingSwapsTheStatesByFadeThrough() {
        show(set = true)
        openSheet()

        walk("Ending", MotionRule(SWAP_MILLIS)) {
            graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
            graph.player.progress.value = PlayerProgress()
        }
    }

    protected companion object {
        const val AT_ONCE = 0L

        /** Material's sheet rising into place at the default spatial spring. */
        const val OPEN_MILLIS = 500L

        /** The fade-through. */
        const val SWAP_MILLIS = 304L

        /** A tile's colour changing at the fast effects spring, and the line fading through. */
        const val CHOICE_MILLIS = 304L
    }
}

/** The walks with the motion check. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
open class SleepTimerSheetMotionTest : SleepTimerSheetWalks() {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    override val compose: AndroidComposeTestRule<*, ComponentActivity> = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(rule: MotionRule, change: () -> Unit) = compose.assertMotion(rule, change)
}

/**
 * The walks at 420dpi, where a dp is not a whole number of pixels, so that rooms and lines round
 * unlike at xhdpi.
 */
@Config(qualifiers = "en-rGB-w411dp-h891dp-420dpi")
class SleepTimerSheetMotionAt420dpiTest : SleepTimerSheetMotionTest()

/** The walks with text at 200%, where the lengths and buttons take more rows. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class SleepTimerSheetMotionAtLargeTextTest : SleepTimerSheetMotionTest()

/** The same walks with Android's Remove animations setting on: each change is instant. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SleepTimerSheetMotionWithoutAnimationsTest : SleepTimerSheetWalks() {
    private val rule =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    override val compose: AndroidComposeTestRule<*, ComponentActivity> = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(rule: MotionRule, change: () -> Unit) = compose.assertInstant(null, change)

    override fun checkOpening(rule: MotionRule, change: () -> Unit) = change()
}
