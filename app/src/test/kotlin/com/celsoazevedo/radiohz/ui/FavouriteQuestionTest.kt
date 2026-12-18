package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertNoRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.testing.recreate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The question before a favourite is removed, in the whole app (docs/features/favourites.md, adding
 * and removing): it stays open through a rotation, and goes without acting once its station is no
 * longer a favourite.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouriteQuestionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    /** The activity's content, as MainActivity sets it, one lambda for every activity. */
    private val content: @Composable () -> Unit = { RadioHzApp(graph) }

    private val harbour = SampleData.favourites[0]

    /** The whole app, playing Harbour Jazz, a favourite, with Now playing open. */
    private fun showPlayer() {
        graph.player.state.value = SampleData.playing
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
    }

    private fun heart(label: String) = compose.onNodeWithContentDescription(label)

    @Test
    fun theQuestionStaysOpenThroughARotationAndRemoveStillRemoves() {
        showPlayer()
        heart("Remove from favourites").performClick()
        compose.assertRemoveQuestion("Harbour Jazz")

        compose.recreate(content, qualifiers = "+w891dp-h411dp-land")

        compose.assertRemoveQuestion("Harbour Jazz")
        compose.answerRemoveQuestion()
        compose.onNodeWithText("Harbour Jazz removed from favourites").assertIsDisplayed()
        assertTrue(graph.favourites.current.none { it.station == harbour.station })
    }

    @Test
    fun theQuestionGoesWithoutActingOnceTheStationIsNoLongerAFavourite() {
        showPlayer()
        heart("Remove from favourites").performClick()
        compose.assertRemoveQuestion("Harbour Jazz")

        // Removed by another path meanwhile, then added again: the question does not come back.
        runBlocking { graph.favourites.remove(harbour.station.id) }
        compose.waitForIdle()
        compose.assertNoRemoveQuestion()
        runBlocking { graph.favourites.restore(harbour) }
        compose.waitForIdle()

        compose.assertNoRemoveQuestion()
        heart("Remove from favourites").assertIsDisplayed()
        compose.onNodeWithText("Harbour Jazz removed from favourites").assertDoesNotExist()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }
}
