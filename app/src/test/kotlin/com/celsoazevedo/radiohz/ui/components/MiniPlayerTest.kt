package com.celsoazevedo.radiohz.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.descendants
import com.celsoazevedo.radiohz.testing.isWholeOnOneLine
import com.celsoazevedo.radiohz.testing.roots
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.ui.format.formatClock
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
 * The mini player on the narrowest phones, at 200% text and right to left, and what a screen reader
 * hears from it while it changes (docs/features/frame-and-navigation.md, mini player).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
class MiniPlayerTest {
    @get:Rule val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private val longSong = SampleData.tracks.getValue(SampleData.sessionWithSongs)[1].song

    /** The mini player as a phone's frame shows it, the window's full width. */
    private fun show(
        item: PlayerItem = PlayerItem.LiveStation(SampleData.longName),
        song: SongState = SongState.Known(longSong),
        recorded: Duration? = 10.hours + 2.minutes,
        castingTo: CastingTo? = null,
    ) {
        compose.showComponents {
            MiniPlayer(
                item,
                PlayerStatus.Playing,
                song,
                recorded,
                {},
                {},
                castingTo = castingTo,
            )
        }
    }

    /**
     * While casting, the device takes the song's place, and is heard as what it is, and whether
     * what plays goes to it through this device.
     */
    @Test
    fun whileCastingTheSecondLineNamesTheDevice() {
        var throughPhone by mutableStateOf(false)
        compose.showComponents {
            MiniPlayer(
                PlayerItem.LiveStation(SampleData.longName),
                PlayerStatus.Playing,
                SongState.Known(longSong),
                null,
                {},
                {},
                castingTo = CastingTo("Television", throughPhone),
            )
        }
        fun assertHeard(label: String) =
            compose
                .onNode(hasClickAction() and hasText(SampleData.longName.name))
                .assert(hasContentDescription(label))
                .assert(!hasText(longSong.title.orEmpty(), substring = true))

        compose.onNodeWithText("Television", useUnmergedTree = true).assertDoesNotExist()
        assertHeard("Casting to Television")

        throughPhone = true
        compose.waitForIdle()

        assertHeard("Casting to Television through this device")
    }

    /** A saved recording keeps its own line, whatever device is chosen. */
    @Test
    fun aSavedRecordingNamesNoDevice() {
        show(item = SampleData.playingRecording.item!!, castingTo = CastingTo("Television", true))

        compose
            .onNode(hasContentDescription("Casting to", substring = true), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    /** A screen reader says what a tap does: it opens the player. */
    @Test
    fun aTapSaysItOpensThePlayer() {
        show()
        val player = compose.onNode(hasClickAction() and hasText(SampleData.longName.name))
        val click =
            player.serviceInfo().actionList.single {
                it.id == AccessibilityNodeInfo.ACTION_CLICK
            }
        assertEquals("Open the player", click.label)
    }

    @Test
    fun at200PercentOn320DpTheNameAndSongTakeALineEachAndTheTimerAndButtonStayWhole() {
        show()

        listOf(SampleData.longName.name, "Karim Haddad · ${longSong.title}").forEach { text ->
            val layout = textLayouts(textNode(text)).single()
            assertEquals(text, 1, layout.lineCount)
            assertTrue(text, layout.isLineEllipsized(0))
            // The mini player, read as one item, has it in full.
            compose
                .onNode(hasClickAction() and hasText(SampleData.longName.name))
                .assert(hasText(text))
        }
        compose.onNodeWithText("10:02:00", useUnmergedTree = true).assert(isWholeOnOneLine())
        val player = compose.onNode(hasClickAction() and hasText(SampleData.longName.name)).bounds()
        val timer =
            compose
                .onNodeWithContentDescription("Recording · 10:02:00", useUnmergedTree = true)
                .bounds()
        val pause = compose.onNodeWithContentDescription("Pause").bounds()
        assertTrue("$timer in $player", player.contains(timer))
        assertTrue("$pause in $player", player.contains(pause))
        assertTrue("$timer before $pause", timer.right <= pause.left)
        compose.assertAccessible()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(qualifiers = "+w360dp")
    fun at200PercentOn360DpTheSameHolds() {
        show()

        compose.onNodeWithText("10:02:00", useUnmergedTree = true).assert(isWholeOnOneLine())
        compose.assertAccessible()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(qualifiers = "+ar-rXB")
    fun rightToLeftThePlayerMirrorsWithTheButtonAtTheLeft() {
        show(item = PlayerItem.LiveStation(SampleData.harbourJazz))

        val pause = resources.getString(R.string.pause)
        val time = formatClock(10.hours + 2.minutes, resources.configuration.locales[0])
        val name = textNode(SampleData.harbourJazz.name).bounds()
        val timer = compose.onNodeWithText(time, useUnmergedTree = true).bounds()
        val button = compose.onNodeWithContentDescription(pause, useUnmergedTree = true).bounds()
        assertTrue("$button left of $timer", button.right <= timer.left)
        assertTrue("$timer left of $name", timer.right <= name.left)
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(fontScale = 1f)
    fun anArabicNameAndSongSitInAnEnglishPlayer() {
        val song = Song("كريم حداد - أغنية الصباح", "كريم حداد", "أغنية الصباح")
        show(item = PlayerItem.LiveStation(SampleData.rightToLeft), song = SongState.Known(song))

        // The text keeps the place of an English player's: between the logo and the timer.
        val name = textNode(SampleData.rightToLeft.name).bounds()
        val timer = compose.onNodeWithText("10:02:00", useUnmergedTree = true).bounds()
        assertTrue("$name left of $timer", name.right <= timer.left)
        assertEquals(
            listOf(
                "راديو المدينة, \u2068كريم حداد\u2069 · \u2068أغنية الصباح\u2069, Recording · 10:02:00 {click: Open the player}",
                "Pause [button] {click}",
            ),
            compose.screenReaderStops(),
        )
        compose.assertNoTextCutOff()
    }

    /** The recording timer moves on with the time recorded, from 12:48 to 12:49. */
    @Test
    fun theRecordingTimerMovesOn() {
        var recorded by mutableStateOf<Duration?>(12.minutes + 48.seconds)
        compose.showComponents {
            MiniPlayer(
                PlayerItem.LiveStation(SampleData.harbourJazz),
                PlayerStatus.Playing,
                SongState.NotKnownYet,
                recorded,
                {},
                {},
            )
        }
        compose.onNodeWithText("12:48", useUnmergedTree = true).assertExists()

        recorded = 12.minutes + 49.seconds
        compose.waitForIdle()

        compose.onNodeWithText("12:49", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("12:48", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun nothingInTheMiniPlayerAnnouncesItselfAsTheSongAndTimerChange() {
        var song by mutableStateOf<SongState>(SongState.NotKnownYet)
        var recorded by mutableStateOf<Duration?>(null)
        compose.showComponents {
            MiniPlayer(
                PlayerItem.LiveStation(SampleData.harbourJazz),
                PlayerStatus.Playing,
                song,
                recorded,
                {},
                {},
            )
        }

        val songs =
            listOf(
                SongState.None,
                SongState.Known(
                    Song("Blue Pier Quartet - Low Tide", "Blue Pier Quartet", "Low Tide"),
                ),
                SongState.Known(longSong),
            )
        for (next in songs) {
            song = next
            for (second in 0..2) {
                recorded = 12.minutes + second.seconds
                compose.waitForIdle()
                // No live region, which TalkBack would read at each change, and no state
                // description, which it reads when it changes on the item in focus: the new song
                // and each second of the timer are there to read, not announced.
                compose
                    .roots(useUnmergedTree = true)
                    .flatMap { descendants(it) }
                    .forEach { node ->
                        assertTrue(
                            "node ${node.id} is a live region",
                            SemanticsProperties.LiveRegion !in node.config,
                        )
                        assertTrue(
                            "node ${node.id} has a state description",
                            SemanticsProperties.StateDescription !in node.config,
                        )
                    }
            }
        }
    }

    /**
     * While the player connects, waits for the network or reconnects, the loading ring shows around
     * Pause, centred on it, and goes once the sound plays, the player is paused or fails; Pause
     * stays where it is, reachable and read as before, and the ring adds nothing to read.
     */
    @Test
    @Config(fontScale = 1f)
    fun whileLoadingTheRingShowsAroundPauseWhichStaysReachable() {
        var status by mutableStateOf(PlayerStatus.Connecting)
        var pressed = 0
        compose.showComponents {
            MiniPlayer(
                PlayerItem.LiveStation(SampleData.harbourJazz),
                status,
                SongState.NotKnownYet,
                null,
                {},
                { pressed++ },
            )
        }
        val stops = compose.screenReaderStops()
        for (loading in
            listOf(
                PlayerStatus.Connecting,
                PlayerStatus.WaitingForNetwork,
                PlayerStatus.Reconnecting,
            )) {
            status = loading
            compose.waitForIdle()
            val ring = compose.onNodeWithTag(LOADING_RING_TAG, useUnmergedTree = true).bounds()
            val pause = compose.onNodeWithContentDescription("Pause").bounds()
            assertEquals(loading.name, pause.center.x, ring.center.x, 0.5f)
            assertEquals(loading.name, pause.center.y, ring.center.y, 0.5f)
            assertTrue("$ring around the icon of $pause", ring.width >= pause.width * 0.8f)
        }
        compose.onNodeWithContentDescription("Pause").performClick()
        assertEquals(1, pressed)
        assertEquals(stops, compose.screenReaderStops())

        for (still in listOf(PlayerStatus.Playing, PlayerStatus.Paused, PlayerStatus.Error)) {
            status = PlayerStatus.Connecting
            compose.waitForIdle()
            status = still
            compose.waitForIdle()
            compose.onNodeWithTag(LOADING_RING_TAG, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    /** The unmerged text node that shows [text]. */
    private fun textNode(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()

    private fun SemanticsNodeInteraction.bounds(): Rect =
        getUnclippedBoundsInRoot().let {
            with(compose.density) {
                Rect(it.left.toPx(), it.top.toPx(), it.right.toPx(), it.bottom.toPx())
            }
        }

    private fun androidx.compose.ui.semantics.SemanticsNode.bounds(): Rect =
        Rect(positionInRoot, size.toSize())

    private fun Rect.contains(other: Rect) =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom
}
