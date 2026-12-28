package com.celsoazevedo.radiohz.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/** The tabs, in order, with each one's first page, label and icons. */
enum class Tab(
    val root: Destination,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
) {
    Stations(
        Destination.Stations,
        R.string.tab_stations,
        R.drawable.ic_radio,
        R.drawable.ic_radio_filled,
    ),
    Favourites(
        Destination.Favourites,
        R.string.tab_favourites,
        R.drawable.ic_favorite,
        R.drawable.ic_favorite_filled,
    ),
    History(
        Destination.History(),
        R.string.tab_history,
        R.drawable.ic_history,
        R.drawable.ic_history_filled,
    ),
    Alarms(
        Destination.Alarms,
        R.string.alarms_title,
        R.drawable.ic_alarm,
        R.drawable.ic_alarm_filled,
    ),
}

/**
 * Which of History, Recording, Alarms, the Alarms tab and Cast are switched on
 * (docs/features/settings-and-menu.md, settings), and what follows from it for the tabs
 * (docs/features/frame-and-navigation.md, what it shows). The frame reads the settings and provides
 * it to every page as [LocalFeatures].
 */
data class Features(
    val history: Boolean = true,
    val recording: Boolean = true,
    val alarms: Boolean = true,
    val alarmsTab: Boolean = false,
    val cast: Boolean = true,
) {
    /**
     * The tabs shown, in order: the third, History, stands for Recordings alone while only
     * Recording is on, and is gone with both off. Alarms is last, while both its switches are on.
     */
    val tabs: List<Tab>
        get() =
            Tab.entries.filter {
                when (it) {
                    Tab.Stations,
                    Tab.Favourites -> true
                    Tab.History -> history || recording
                    Tab.Alarms -> alarms && alarmsTab
                }
            }

    /** The tabs inside the History page: Listening and Tracks with History, Recordings with it. */
    val historyTabs: List<HistoryTab>
        get() =
            HistoryTab.entries.filter {
                if (it == HistoryTab.Recordings) recording else history
            }

    /** [tab]'s label: the third tab is "Recordings" while only Recording is on. */
    @StringRes
    fun label(tab: Tab): Int =
        if (tab == Tab.History && !history) R.string.tab_recordings else tab.label

    /**
     * [tab]'s icon, filled when [selected]: the third tab's is a record dot while it is Recordings.
     */
    @DrawableRes
    fun icon(tab: Tab, selected: Boolean): Int =
        when {
            tab == Tab.History && !history ->
                if (selected) R.drawable.ic_fiber_manual_record_filled
                else R.drawable.ic_fiber_manual_record
            selected -> tab.selectedIcon
            else -> tab.icon
        }

    /**
     * The tab the app opens on for [page]: for Automatic, Favourites while there is a favourite,
     * [anyFavourite], and Stations while there is none; Stations when the page's tab is hidden.
     */
    fun startTab(page: StartPage, anyFavourite: Boolean): Tab =
        when (page) {
            StartPage.Automatic -> if (anyFavourite) Tab.Favourites else Tab.Stations
            StartPage.Stations -> Tab.Stations
            StartPage.Favourites -> Tab.Favourites
            StartPage.History -> if (Tab.History in tabs) Tab.History else Tab.Stations
            StartPage.Alarms -> if (Tab.Alarms in tabs) Tab.Alarms else Tab.Stations
        }

    /**
     * The tab [key] belongs to, or null for a page any tab can open (Now playing, Settings), as
     * Alarms is while it is no tab.
     */
    fun tabOf(key: NavKey): Tab? =
        when (key) {
            Destination.Stations,
            Destination.Genres,
            Destination.Countries,
            Destination.YourStations,
            is Destination.StationList -> Tab.Stations
            Destination.Favourites -> Tab.Favourites
            is Destination.History,
            is Destination.Session,
            is Destination.RecordingDetails -> Tab.History
            Destination.Alarms -> Tab.Alarms.takeIf { it in tabs }
            else -> null
        }

    /**
     * The selected tab for [backStack]: the tab of the topmost page that belongs to one, so a page
     * any tab can open keeps the tab it was opened from selected.
     */
    fun selectedTab(backStack: List<NavKey>): Tab =
        backStack.asReversed().firstNotNullOfOrNull(::tabOf) ?: Tab.Stations
}

/** Which of History, Recording, Alarms, the Alarms tab and Cast the settings switch on. */
val Settings.features: Features
    get() = Features(history, recording, alarms, alarmsTab == true, cast)

/** The switches the tabs follow, as the frame read them; every page reads them here. */
val LocalFeatures = staticCompositionLocalOf { Features() }

/**
 * Chooses a tab as the bar does, through the frame's own choice, so that a page sending the user to
 * a tab, as Favourites' Find stations does, moves as the bar's tap does. Nothing without the frame.
 */
val LocalSelectTab = staticCompositionLocalOf<(Tab) -> Unit> { {} }

/**
 * The tabs tapped while their first page was the page shown, each as it is tapped, from the bar or
 * the rail; the frame's, and nothing without the frame. A page reads it with [TabReselectHandler].
 */
val LocalTabReselections = staticCompositionLocalOf<Flow<Tab>> { emptyFlow() }

/**
 * Calls [action] each time [tab] is tapped while its first page is the page shown, so that the page
 * goes back to its top (docs/features/frame-and-navigation.md, actions).
 */
@Composable
fun TabReselectHandler(tab: Tab, action: suspend () -> Unit) {
    val reselections = LocalTabReselections.current
    val currentAction by rememberUpdatedState(action)
    LaunchedEffect(reselections, tab) {
        // Each in a coroutine of its own: a scroll that a touch on the list stops ends in a
        // cancellation, which would otherwise end the collecting too.
        reselections.collect { if (it == tab) launch { currentAction() } }
    }
}

/**
 * Opens [tab]: its first page on top of Stations, which is the first page of the app, so Back from
 * another tab returns to Stations. Choosing the tab that is already open returns to its first page.
 * Returns whether that page was already the page shown, which stays as it is.
 */
fun MutableList<NavKey>.selectTab(tab: Tab): Boolean {
    val keep = if (tab == Tab.Stations) 1 else 2
    val shown = size == keep && last() == tab.root
    if (tab != Tab.Stations && getOrNull(1) != tab.root) {
        subList(1, size).clear()
        add(tab.root)
    }
    if (size > keep) subList(keep, size).clear()
    return shown
}

/**
 * Opens [tab] under Now playing, the page on top, which stays on top: the back stack choosing the
 * tab gives, with Now playing over it. The frame then removes Now playing as a step back, so that
 * it closes as Close does, over the tab's page, rather than being replaced by it.
 */
fun MutableList<NavKey>.selectTabUnderPlayer(tab: Tab) {
    val player = removeAt(lastIndex)
    selectTab(tab)
    add(player)
}
