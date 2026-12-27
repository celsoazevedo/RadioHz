package com.celsoazevedo.radiohz.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Which move one page gives way to another with, from the two back stacks and the pages' tabs. */
class PageMoveTest {
    private val backStack = mutableListOf<NavKey>(Destination.Stations)
    private val navigator = BackStackNavigator(backStack)

    /** The move from the back stack as it is to the one [change] leaves. */
    private fun moveOf(change: () -> Unit): PageMove {
        val before = backStack.toList()
        change()
        return pageMove(before, backStack.toList(), Features()::tabOf)
    }

    @Test
    fun aPageOpenedFromTheOneShownMovesForward() {
        assertEquals(PageMove.Forward, moveOf { navigator.navigate(Destination.Settings) })
    }

    /**
     * Add a station opens over the page shown, and its form over it, each as a page opened from the
     * one shown; Back from the form, and the form saved, which closes both at once, move back.
     */
    @Test
    fun addAStationAndItsFormMoveForwardAndBack() {
        backStack.selectTab(Tab.Favourites)

        assertEquals(PageMove.Forward, moveOf { navigator.navigate(Destination.AddStation) })
        assertEquals(PageMove.Forward, moveOf { navigator.navigate(Destination.StationForm()) })
        assertEquals(PageMove.Back, moveOf { navigator.back() })
        navigator.navigate(Destination.StationForm())
        assertEquals(
            PageMove.Back,
            moveOf {
                navigator.back()
                navigator.back()
            },
        )
        assertEquals(listOf(Destination.Stations, Destination.Favourites), backStack)
    }

    @Test
    fun backToThePageItWasOpenedFromMovesBack() {
        navigator.navigate(Destination.Settings)

        assertEquals(PageMove.Back, moveOf { navigator.back() })
    }

    @Test
    fun anotherTabMovesAcross() {
        assertEquals(PageMove.Across, moveOf { backStack.selectTab(Tab.Favourites) })
        assertEquals(PageMove.Across, moveOf { backStack.selectTab(Tab.History) })
        assertEquals(PageMove.Across, moveOf { backStack.selectTab(Tab.Stations) })
    }

    /** A page brought up from further down is opened from the page shown, as a new one is. */
    @Test
    fun aPageBroughtToTheTopMovesForward() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.AddStation)

        assertEquals(PageMove.Forward, moveOf { navigator.navigate(Destination.Settings) })
        assertEquals(
            listOf(Destination.Stations, Destination.AddStation, Destination.Settings),
            backStack,
        )
    }

    /**
     * A page brought up without the pages opened from it still moves as a page opened from the one
     * shown: the pages that leave with it are not on screen.
     */
    @Test
    fun aPageBroughtUpAloneMovesForward() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Appearance)
        navigator.navigate(Destination.NowPlaying)

        assertEquals(PageMove.Forward, moveOf { navigator.navigate(Destination.Settings) })
        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.Settings),
            backStack,
        )
    }

    /**
     * A page brought up from a page opened from it, as the pane's Menu › Settings beside
     * Appearance, leaves the back stack as Back does, and moves as Back.
     */
    @Test
    fun aPageBroughtUpFromAPageOpenedFromItMovesBack() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Appearance)

        assertEquals(PageMove.Back, moveOf { navigator.navigate(Destination.Settings) })
        assertEquals(listOf(Destination.Stations, Destination.Settings), backStack)
    }

    /** Pages taken away from under the page shown do not make a page brought up move across. */
    @Test
    fun aPageBroughtUpWithPagesTakenAwayMovesForward() {
        val from =
            listOf<NavKey>(
                Destination.Stations,
                Destination.Settings,
                Destination.Appearance,
                Destination.NowPlaying,
            )
        val to = listOf<NavKey>(Destination.Stations, Destination.NowPlaying, Destination.Settings)

        assertEquals(PageMove.Forward, pageMove(from, to, Features()::tabOf))
    }

    /** Pages swapped round, not one brought to the top, move across. */
    @Test
    fun anyOtherChangeMovesAcross() {
        val from = listOf<NavKey>(Destination.Stations, Destination.Settings, Destination.About)
        val to = listOf<NavKey>(Destination.Stations, Destination.Help, Destination.About)

        assertEquals(PageMove.Across, pageMove(from, to, Features()::tabOf))
    }

    /**
     * A scene of the back stack [keys], each entry with its page's tab, as the frame gives them.
     */
    private class StackScene(keys: List<NavKey>) : Scene<NavKey> {
        private val all = keys.map { NavEntry(it) {}.withTab(it, Features().tabOf(it)) }
        override val key: Any = keys
        override val entries = all.takeLast(1)
        override val previousEntries = all.dropLast(1)
        override val content: @Composable () -> Unit = {}
    }

    /** The move between two scenes reads each page's tab from its entry. */
    @Test
    fun theMoveBetweenScenesReadsThePagesTabsFromTheirEntries() {
        val stations = StackScene(listOf(Destination.Stations))
        val favourites = StackScene(listOf(Destination.Stations, Destination.Favourites))
        val settings = StackScene(listOf(Destination.Stations, Destination.Settings))

        assertEquals(PageMove.Across, pageMove(stations, favourites))
        assertEquals(PageMove.Forward, pageMove(stations, settings))
        assertEquals(PageMove.Back, pageMove(settings, stations))
    }

    /**
     * Each page's tab goes with its entry, which the move reads; a page of no tab keeps its entry
     * as it is.
     */
    @Test
    fun aPagesTabGoesInItsEntry() {
        val favourites = NavEntry<NavKey>(Destination.Favourites) {}
        val settings = NavEntry<NavKey>(Destination.Settings) {}

        val withTab = favourites.withTab(Destination.Favourites, Tab.Favourites)

        assertEquals(favourites.contentKey, withTab.contentKey)
        assertEquals(1, withTab.metadata.values.count { it == Tab.Favourites })
        assertSame(settings, settings.withTab(Destination.Settings, null))
    }
}
