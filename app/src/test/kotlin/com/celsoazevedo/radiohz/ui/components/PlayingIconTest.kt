package com.celsoazevedo.radiohz.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ExperimentalComposeRuntimeApi
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.tooling.CompositionObserver
import androidx.compose.runtime.tooling.ObservableComposition
import androidx.compose.runtime.tooling.setObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.SampleData
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUiAutomation

/**
 * The playing icon (docs/design-system.md, the playing station): its bars move only while the
 * player has sound from its station; while the station loads it is the loading ring; at rest it is
 * the glyph itself; and it moves by drawing alone, composing nothing again.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PlayingIconTest {
    @get:Rule val compose = createComposeRule()

    private val player = FakeRadioPlayer()

    private val station = SampleData.harbourJazz

    @Test
    fun itMovesWhileThePlayerHasSoundFromItsStation() {
        show(SampleData.playing)

        assertTrue(moves())
    }

    @Test
    fun itIsStillWhileTheStationIsPausedOrFails() {
        show(SampleData.playing)
        listOf(PlayerStatus.Paused, PlayerStatus.Error).forEach { status ->
            player.state.value = SampleData.playing.copy(status = status)
            assertFalse(status.name, moves())
        }
        // And moves again once the sound is back.
        player.state.value = SampleData.playing
        assertTrue(moves())
    }

    /**
     * While its station connects, waits for the network or reconnects, the icon is the loading
     * ring, which turns; once the sound is back, the bars again.
     */
    @Test
    fun itTurnsAsTheLoadingRingWhileTheStationLoads() {
        show(SampleData.playing.copy(status = PlayerStatus.Paused))
        val glyph = image()
        LOADING.forEach { status ->
            player.state.value = SampleData.playing.copy(status = status)
            assertTrue(status.name, moves())
            assertFalse(status.name, image().sameAs(glyph))
        }
        player.state.value = SampleData.playing
        assertTrue(moves())
    }

    /** Another station's loading leaves the icon still: only the loading station's turns. */
    @Test
    fun itIsStillWhileAnotherStationLoads() {
        show(
            SampleData.playing.copy(
                item = PlayerItem.LiveStation(SampleData.nowherePop),
                status = PlayerStatus.Connecting,
            ),
        )

        assertFalse(moves())
    }

    @Test
    fun itIsStillWhileAnotherStationOrARecordingOfItsStationPlays() {
        show(SampleData.playing.copy(item = PlayerItem.LiveStation(SampleData.nowherePop)))
        assertFalse(moves())

        player.state.value =
            SampleData.playingRecording.copy(
                item =
                    PlayerItem.SavedRecording(
                        SampleData.recordingAac.copy(station = station),
                    ),
            )
        assertFalse(moves())
    }

    @Test
    fun itIsStillWithAnimationsRemoved() {
        ShadowUiAutomation.setAnimationScaleCompat(0f)
        show(SampleData.playing)

        assertFalse(moves())
    }

    /**
     * Still, it is drawn as the glyph is as an icon, so that no screenshot changes: each pixel the
     * same, but for rounding where the two are blended, by at most one level of one channel.
     */
    @Test
    fun atRestItIsTheGlyphItself() {
        player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.showComponents(player = player) {
            Column {
                PlayingIcon(station.id, Color(0xFF3A5BA9), Modifier.size(18.dp))
                Icon(
                    painterResource(R.drawable.ic_graphic_eq),
                    contentDescription = null,
                    tint = Color(0xFF3A5BA9),
                    modifier = Modifier.size(18.dp).testTag(GLYPH),
                )
            }
        }

        val icon = compose.onNodeWithTag(PLAYING_ICON_TAG).captureToImage().asAndroidBitmap()
        val glyph = compose.onNodeWithTag(GLYPH).captureToImage().asAndroidBitmap()
        assertEquals(glyph.width to glyph.height, icon.width to icon.height)
        for (x in 0 until icon.width) {
            for (y in 0 until icon.height) {
                val a = icon.getPixel(x, y)
                val b = glyph.getPixel(x, y)
                listOf(0, 8, 16, 24).forEach { shift ->
                    val apart = abs((a shr shift and 0xFF) - (b shr shift and 0xFF))
                    assertTrue("($x, $y)", apart <= 1)
                }
            }
        }
    }

    /**
     * Its bars are read only while drawing: while it moves, frame after frame, no scope of the
     * composition is composed again.
     */
    @Test
    fun itMovesWithoutComposingAnythingAgain() = assertMovesWithoutComposing(SampleData.playing)

    /** The loading ring, too, turns by drawing alone. */
    @Test
    fun theLoadingRingTurnsWithoutComposingAnythingAgain() =
        assertMovesWithoutComposing(SampleData.playing.copy(status = PlayerStatus.Connecting))

    @OptIn(ExperimentalComposeRuntimeApi::class)
    private fun assertMovesWithoutComposing(state: PlayerState) {
        var composed = 0
        val counting =
            object : CompositionObserver {
                override fun onBeginComposition(composition: ObservableComposition) = Unit

                override fun onScopeEnter(scope: RecomposeScope) {
                    composed++
                }

                override fun onReadInScope(scope: RecomposeScope, value: Any) = Unit

                override fun onScopeExit(scope: RecomposeScope) = Unit

                override fun onEndComposition(composition: ObservableComposition) = Unit

                override fun onScopeInvalidated(scope: RecomposeScope, value: Any?) = Unit

                override fun onScopeDisposed(scope: RecomposeScope) = Unit
            }
        player.state.value = state
        compose.mainClock.autoAdvance = false
        compose.showComponents(player = player) {
            val composition = currentComposer.composition
            DisposableEffect(composition) {
                val handle = composition.setObserver(counting)
                onDispose { handle?.dispose() }
            }
            PlayingIcon(station.id, Color.Black)
        }
        compose.mainClock.advanceTimeBy(100)
        composed = 0

        val drawn =
            List(10) {
                compose.mainClock.advanceTimeBy(160)
                compose.onNodeWithTag(PLAYING_ICON_TAG).captureToImage().asAndroidBitmap()
            }

        assertTrue(drawn.zipWithNext().all { (before, after) -> !before.sameAs(after) })
        assertEquals(0, composed)
    }

    private fun show(state: PlayerState) {
        player.state.value = state
        compose.mainClock.autoAdvance = false
        compose.showComponents(player = player) { PlayingIcon(station.id, Color.Black) }
        compose.mainClock.advanceTimeBy(100)
    }

    private fun image() = compose.onNodeWithTag(PLAYING_ICON_TAG).captureToImage().asAndroidBitmap()

    /** Whether the icon looks different 500 ms on. */
    private fun moves(): Boolean {
        compose.mainClock.advanceTimeBy(100)
        val before = compose.onNodeWithTag(PLAYING_ICON_TAG).captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(500)
        val after = compose.onNodeWithTag(PLAYING_ICON_TAG).captureToImage().asAndroidBitmap()
        return !before.sameAs(after)
    }

    private companion object {
        const val GLYPH = "glyph"

        /** The statuses in which the player loads its station. */
        val LOADING =
            listOf(
                PlayerStatus.Connecting,
                PlayerStatus.WaitingForNetwork,
                PlayerStatus.Reconnecting,
            )
    }
}

/**
 * The playing icon with Android's Remove animations setting on, which Compose reads as a motion
 * duration scale of 0 ([AnimationsRemoved]): the loading ring is still, a ring in place of the
 * glyph, so a station loading still shows apart from one paused or playing.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PlayingIconWithoutAnimationsTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    private val player = FakeRadioPlayer()

    @Test
    fun theLoadingRingIsStillInPlaceOfTheGlyph() {
        ShadowUiAutomation.setAnimationScaleCompat(0f)
        player.state.value = SampleData.playing
        compose.mainClock.autoAdvance = false
        compose.showComponents(player = player) {
            PlayingIcon(SampleData.harbourJazz.id, Color.Black)
        }
        compose.mainClock.advanceTimeBy(100)
        val glyph = image()
        for (status in
            listOf(
                PlayerStatus.Connecting,
                PlayerStatus.WaitingForNetwork,
                PlayerStatus.Reconnecting,
            )) {
            player.state.value = SampleData.playing.copy(status = status)
            compose.mainClock.advanceTimeBy(100)
            val ring = image()
            assertFalse("$status: the glyph", ring.sameAs(glyph))
            compose.mainClock.advanceTimeBy(500)
            assertTrue("$status: still", image().sameAs(ring))
        }
        player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.mainClock.advanceTimeBy(100)
        assertTrue(image().sameAs(glyph))
    }

    private fun image() = compose.onNodeWithTag(PLAYING_ICON_TAG).captureToImage().asAndroidBitmap()
}
