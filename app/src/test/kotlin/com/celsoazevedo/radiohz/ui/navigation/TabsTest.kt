package com.celsoazevedo.radiohz.ui.navigation

import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.data.model.ListKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Which tab is selected, and what choosing a tab does to the back stack. */
class TabsTest {
    @Test
    fun aPageAnyTabCanOpenKeepsTheTabItWasOpenedFrom() {
        // back stack, selected tab
        val table =
            listOf(
                listOf(Destination.Stations) to Tab.Stations,
                listOf(Destination.Stations, Destination.NowPlaying) to Tab.Stations,
                listOf(Destination.Stations, Destination.StationList(ListKey.PopularWorldwide)) to
                    Tab.Stations,
                listOf(Destination.Stations, Destination.Genres) to Tab.Stations,
                listOf(Destination.Stations, Destination.Favourites, Destination.YourStations) to
                    Tab.Stations,
                listOf(Destination.Stations, Destination.Countries, Destination.NowPlaying) to
                    Tab.Stations,
                listOf(Destination.Stations, Destination.Favourites, Destination.NowPlaying) to
                    Tab.Favourites,
                listOf(Destination.Stations, Destination.Favourites, Destination.Settings) to
                    Tab.Favourites,
                listOf(Destination.Stations, Destination.History(), Destination.Session(4)) to
                    Tab.History,
                listOf(
                    Destination.Stations,
                    Destination.History(),
                    Destination.RecordingDetails(7),
                ) to Tab.History,
                listOf(
                    Destination.Stations,
                    Destination.NowPlaying,
                    Destination.StationDetails("id"),
                ) to Tab.Stations,
                listOf(
                    Destination.Stations,
                    Destination.NowPlaying,
                    Destination.History(HistoryTab.Tracks, "id"),
                ) to Tab.History,
            )
        table.forEach { (backStack, tab) ->
            assertEquals("$backStack", tab, Features().selectedTab(backStack))
        }
    }

    /** A tab while both its switches are on; else a page of the menu's, over the tab under it. */
    @Test
    fun alarmsIsATabOnlyWhileItsSwitchesAreOn() {
        val backStack = listOf(Destination.Stations, Destination.Favourites, Destination.Alarms)

        for ((alarms, selected) in listOf(false to Tab.Favourites, true to Tab.Alarms)) {
            val features = Features(alarmsTab = alarms)
            assertEquals(alarms, Tab.Alarms in features.tabs)
            assertEquals(selected, features.selectedTab(backStack))
        }
        assertEquals(Tab.Alarms, Features(alarmsTab = true).tabs.last())
        assertFalse(Tab.Alarms in Features(alarms = false, alarmsTab = true).tabs)
    }

    @Test
    fun choosingATabOpensItsFirstPageOverStations() {
        // back stack before, tab chosen, back stack after
        val favourites = listOf(Destination.Stations, Destination.Favourites)
        val table =
            listOf(
                Triple(listOf(Destination.Stations), Tab.Favourites, favourites),
                Triple(favourites, Tab.Stations, listOf(Destination.Stations)),
                Triple(
                    listOf(Destination.Stations, Destination.StationList(ListKey.PopularWorldwide)),
                    Tab.History,
                    listOf(Destination.Stations, Destination.History()),
                ),
                // The tab that is open returns to its first page.
                Triple(favourites + Destination.NowPlaying, Tab.Favourites, favourites),
                Triple(
                    listOf(Destination.Stations, Destination.History(), Destination.Session(4)),
                    Tab.History,
                    listOf(Destination.Stations, Destination.History()),
                ),
                Triple(
                    listOf(Destination.Stations, Destination.History(HistoryTab.Tracks, "id")),
                    Tab.History,
                    listOf(Destination.Stations, Destination.History()),
                ),
                Triple(
                    listOf(Destination.Stations, Destination.StationList(ListKey.PopularWorldwide)),
                    Tab.Stations,
                    listOf(Destination.Stations),
                ),
            )
        table.forEach { (before, tab, after) ->
            val backStack = before.toMutableList<NavKey>()
            backStack.selectTab(tab)
            assertEquals("$before + $tab", after, backStack)
        }
    }

    /**
     * docs/features/frame-and-navigation.md, actions: choosing a tab says whether its first page
     * was already the page shown, which the frame then takes back to its top, and leaves it as it
     * is.
     */
    @Test
    fun choosingATabSaysWhetherItsFirstPageWasTheOneShown() {
        val favourites = listOf(Destination.Stations, Destination.Favourites)
        val history = listOf(Destination.Stations, Destination.History())
        // back stack before, tab chosen, whether its first page was shown
        val table =
            listOf(
                Triple(listOf(Destination.Stations), Tab.Stations, true),
                Triple(favourites, Tab.Favourites, true),
                Triple(history, Tab.History, true),
                Triple(listOf(Destination.Stations), Tab.Favourites, false),
                // History opened on a station's songs is replaced by its first page.
                Triple(
                    listOf(Destination.Stations, Destination.History(HistoryTab.Tracks, "id")),
                    Tab.History,
                    false,
                ),
                Triple(favourites, Tab.Stations, false),
                Triple(favourites, Tab.History, false),
                Triple(favourites + Destination.Settings, Tab.Favourites, false),
                Triple(history + Destination.Session(4), Tab.History, false),
                Triple(
                    listOf(Destination.Stations, Destination.StationList(ListKey.PopularWorldwide)),
                    Tab.Stations,
                    false,
                ),
                Triple(listOf(Destination.Stations, Destination.Settings), Tab.Stations, false),
            )
        table.forEach { (before, tab, shown) ->
            val backStack = before.toMutableList<NavKey>()
            assertEquals("$before + $tab", shown, backStack.selectTab(tab))
            if (shown) assertEquals("$before + $tab", before, backStack)
        }
    }

    @Test
    fun navigatorPushesAndBackStopsAtTheFirstPage() {
        val backStack = mutableListOf<NavKey>(Destination.Stations)
        val navigator = BackStackNavigator(backStack)

        navigator.navigate(Destination.Settings)
        navigator.back()
        navigator.back()

        assertEquals(listOf(Destination.Stations), backStack)
    }
}
