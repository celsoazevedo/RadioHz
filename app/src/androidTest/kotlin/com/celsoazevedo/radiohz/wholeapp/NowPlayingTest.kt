package com.celsoazevedo.radiohz.wholeapp

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.assumeNowPlayingPage
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.player.NOW_PLAYING_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Now playing as a page on a real Android (docs/features/player.md, opening and closing): a swipe
 * down, through Android's own touch handling, closes it.
 */
@RunWith(AndroidJUnit4::class)
class NowPlayingTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    @Test
    fun aSwipeDownClosesNowPlaying() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.assumeNowPlayingPage()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        waitForTag(FrameTags.MINI_PLAYER)
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        waitForTag(NOW_PLAYING_TAG)
        compose.onNodeWithTag(NOW_PLAYING_TAG).assertIsDisplayed()

        compose.onNodeWithTag(NOW_PLAYING_TAG).performTouchInput {
            swipeDown(startY = height * 0.3f, endY = height * 0.7f)
        }

        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag(NOW_PLAYING_TAG)).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertIsDisplayed()
    }

    /** Waits for a node tagged [tag]: the frame draws once the settings are read. */
    private fun waitForTag(tag: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
