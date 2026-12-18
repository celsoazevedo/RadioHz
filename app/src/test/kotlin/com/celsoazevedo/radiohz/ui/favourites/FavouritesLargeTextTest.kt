package com.celsoazevedo.radiohz.ui.favourites

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertAccessible
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config

/** One state of the Favourites page: how to arrange it and show it. */
class PageCase(
    private val name: String,
    val show: ComposeContentTestRule.(TestAppGraph) -> Unit,
) {
    override fun toString() = name
}

/**
 * Every state of the Favourites page passes the accessibility checks at 200% text (labels, 48 dp
 * targets, no text cut off, Roborazzi's checks), with its menus and snackbar open; at the default
 * size FavouritesScreenTest checks each.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class FavouritesLargeTextTest(private val case: PageCase) {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun isAccessible() {
        case.show(compose, graph)

        compose.assertAccessible()
    }

    companion object {
        private val grid = Settings(favouritesView = FavouritesView.Grid)

        /** The radio icons, not plain squares, under a menu; see FavouritesScreenTest. */
        private fun TestAppGraph.radioIcons() {
            logoStore.failing += SampleData.stations.map { it.id }
        }

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<Array<Any>> =
            listOf(
                    PageCase("loading") {
                        it.favourites.reads.value = Reads.Hang
                        showFavourites(it)
                    },
                    PageCase("empty") {
                        it.favourites.put(emptyList())
                        showFavourites(it)
                    },
                    PageCase("error") {
                        it.favourites.reads.value = Reads.Fail
                        showFavourites(it)
                    },
                    PageCase("list, playing") {
                        it.player.state.value = SampleData.playing
                        showFavourites(it)
                    },
                    PageCase("grid, playing") {
                        it.settings.settings.value = grid
                        it.player.state.value = SampleData.playing
                        showFavourites(it)
                    },
                    PageCase("sort menu") {
                        it.radioIcons()
                        showFavourites(it)
                        onNodeWithContentDescription("Sort: Your order").performClick()
                    },
                    PageCase("press-and-hold menu") {
                        it.radioIcons()
                        showFavourites(it)
                        onNode(favourite(SampleData.nowherePop)).performTouchInput { longClick() }
                    },
                    PageCase("reorder mode, list") {
                        showFavourites(it)
                        onNode(favourite(SampleData.nowherePop)).performTouchInput { longClick() }
                        onNodeWithText("Reorder").performClick()
                    },
                    PageCase("reorder mode, grid") {
                        it.settings.settings.value = grid
                        showFavourites(it)
                        onNode(favourite(SampleData.nowherePop)).performTouchInput { longClick() }
                        onNodeWithText("Reorder").performClick()
                    },
                    PageCase("the question before a removal") {
                        showFavourites(it)
                        onNodeWithContentDescription("Remove Nowhere Pop from favourites")
                            .performClick()
                    },
                    PageCase("Undo snackbar") {
                        showFavourites(it)
                        onNodeWithContentDescription("Remove Nowhere Pop from favourites")
                            .performClick()
                        answerRemoveQuestion()
                    },
                )
                .map { arrayOf(it) }
    }
}
