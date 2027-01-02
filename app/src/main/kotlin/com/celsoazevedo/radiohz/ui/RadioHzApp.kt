package com.celsoazevedo.radiohz.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.DatabaseReset
import com.celsoazevedo.radiohz.data.db.Kept
import com.celsoazevedo.radiohz.data.db.Rescued
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.ui.alarms.AlarmsFrame
import com.celsoazevedo.radiohz.ui.alarms.AlarmsFrameViewModel
import com.celsoazevedo.radiohz.ui.alarms.AlarmsShortcut
import com.celsoazevedo.radiohz.ui.alarms.LocalAlarmsFrame
import com.celsoazevedo.radiohz.ui.alarms.RingingBar
import com.celsoazevedo.radiohz.ui.alarms.alarmsEntries
import com.celsoazevedo.radiohz.ui.alarms.notPressedWhile
import com.celsoazevedo.radiohz.ui.components.AppMenuActions
import com.celsoazevedo.radiohz.ui.components.AppShown
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.LocalAppMenuActions
import com.celsoazevedo.radiohz.ui.components.LocalLogoClears
import com.celsoazevedo.radiohz.ui.components.LocalLogoLoader
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarRoom
import com.celsoazevedo.radiohz.ui.components.LocalStationSearches
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.MessageSnackbar
import com.celsoazevedo.radiohz.ui.components.MiniPlayer
import com.celsoazevedo.radiohz.ui.components.OwedMessages
import com.celsoazevedo.radiohz.ui.components.ProvideFailedLogos
import com.celsoazevedo.radiohz.ui.components.ProvideFavouriteActions
import com.celsoazevedo.radiohz.ui.components.ProvidePageLayout
import com.celsoazevedo.radiohz.ui.components.ProvidePlayerActions
import com.celsoazevedo.radiohz.ui.components.RecordedSoFar
import com.celsoazevedo.radiohz.ui.components.SnackbarRoom
import com.celsoazevedo.radiohz.ui.components.TransferLine
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.castingTo
import com.celsoazevedo.radiohz.ui.components.playOrPause
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.recordedSoFar
import com.celsoazevedo.radiohz.ui.favourites.favouritesEntries
import com.celsoazevedo.radiohz.ui.history.historyEntries
import com.celsoazevedo.radiohz.ui.navigation.BackStackNavigator
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Features
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.LocalSelectTab
import com.celsoazevedo.radiohz.ui.navigation.LocalTabReselections
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.PagePlace
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.features
import com.celsoazevedo.radiohz.ui.navigation.pageModifier
import com.celsoazevedo.radiohz.ui.navigation.pagePreview
import com.celsoazevedo.radiohz.ui.navigation.pageTransition
import com.celsoazevedo.radiohz.ui.navigation.rememberBackPreview
import com.celsoazevedo.radiohz.ui.navigation.selectTab
import com.celsoazevedo.radiohz.ui.navigation.selectTabUnderPlayer
import com.celsoazevedo.radiohz.ui.navigation.withTab
import com.celsoazevedo.radiohz.ui.player.NowPlayingPane
import com.celsoazevedo.radiohz.ui.player.playerEntries
import com.celsoazevedo.radiohz.ui.settings.LocalAddStation
import com.celsoazevedo.radiohz.ui.settings.StationSavedMessage
import com.celsoazevedo.radiohz.ui.settings.TransferMessages
import com.celsoazevedo.radiohz.ui.settings.appearance
import com.celsoazevedo.radiohz.ui.settings.rememberAddStationFrame
import com.celsoazevedo.radiohz.ui.settings.settingsEntries
import com.celsoazevedo.radiohz.ui.stations.stationsEntries
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import java.io.IOException
import kotlin.time.Duration
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The app's root composable: the theme from the settings, then the frame
 * (docs/features/frame-and-navigation.md). Nothing is drawn until the settings are read, and for
 * the Automatic start page whether there is a favourite, so the app never shows one theme and then
 * another, nor Stations and then Favourites. Settings that cannot be read, as when the device's
 * storage fails, show an error with Retry, in the default theme, rather than end the app
 * (docs/data.md, damage to each store). Each of [pagesAsked] is opened over the page shown.
 */
@Composable
fun RadioHzApp(graph: AppGraph, pagesAsked: Flow<Destination> = emptyFlow()) {
    // Each Retry reads the settings again; a read that failed shows the error until then.
    var reads by remember { mutableIntStateOf(0) }
    var unread by remember { mutableStateOf(false) }
    val appearance by
        remember(graph, reads) {
                graph.settings.settings
                    .map { it.appearance }
                    .distinctUntilChanged()
                    .endWhenUnread { unread = true }
            }
            .collectAsStateWithLifecycle(initialValue = null)
    val features by
        remember(graph, reads) {
                graph.settings.settings
                    .map { it.features }
                    .distinctUntilChanged()
                    .endWhenUnread { unread = true }
            }
            .collectAsStateWithLifecycle(initialValue = null)
    // Only Record's question reads it, after a tap: until read, it is no limit.
    val recordingLimit by
        remember(graph, reads) {
                graph.settings.settings
                    .map { it.recordingLimit }
                    .distinctUntilChanged()
                    .endWhenUnread { unread = true }
            }
            .collectAsStateWithLifecycle(initialValue = RecordingLimit.NoLimit)
    // Read once, as the app opens: the frame uses it only to make its first back stack.
    val startTab by
        produceState<Tab?>(null, graph, reads) {
            val settings =
                try {
                    graph.settings.settings.first()
                } catch (_: IOException) {
                    unread = true
                    return@produceState
                }
            val page = settings.startPage
            val anyFavourite =
                page == StartPage.Automatic && readOrNull { graph.favourites.any() } == true
            value = settings.features.startTab(page, anyFavourite)
        }
    if (unread) {
        RadioHzTheme {
            Surface(Modifier.fillMaxSize()) {
                ErrorState(
                    stringResource(R.string.settings_unread),
                    onRetry = {
                        unread = false
                        reads++
                    },
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                )
            }
        }
        return
    }
    val current = appearance ?: return
    val shown = features ?: return
    val start = startTab ?: return
    TellAndroidTheMode(current.mode)
    RadioHzTheme(current.theme, current.mode, current.pureBlack, current.wallpaperColours) {
        SystemBarIcons()
        ProvidePlayerActions(graph.player, shown.recording, recordingLimit) {
            Frame(graph, shown, start, pagesAsked)
        }
    }
}

/**
 * This flow, which ends without a value when the settings cannot be read, an I/O error of the
 * device's storage, after calling [onUnread]; any other failure is thrown on.
 */
private fun <T> Flow<T>.endWhenUnread(onUnread: () -> Unit): Flow<T> = catch {
    if (it !is IOException) throw it
    onUnread()
}

/**
 * Every destination's entry, from each feature's own entry file. The frame keeps this list; a
 * feature changes only its own file.
 */
fun appEntries(graph: AppGraph, navigator: Navigator): (NavKey) -> NavEntry<NavKey> =
    entryProvider {
        stationsEntries(graph, navigator)
        favouritesEntries(graph, navigator)
        historyEntries(graph, navigator)
        playerEntries(graph, navigator)
        alarmsEntries(graph, navigator)
        settingsEntries(graph, navigator)
    }

/**
 * The frame: the tabs in a bottom bar or a rail, the pages, the mini player or the Now playing
 * pane, the player's messages and the app menu, laid out for the window (docs/design-system.md,
 * adaptive layout). Exit goes through [LocalPlayerActions], which asks first while recording. The
 * tabs follow the History, Recording, Alarms and Alarms tab switches, [features], which every page
 * reads as [LocalFeatures]; the app opens on [startTab], unless it brings back the pages it had.
 * Each of [pagesAsked], Alarms while they are on or Now playing, opens over the page shown. A
 * ringing alarm shows over all of it ([RingingBar]).
 */
@Composable
private fun Frame(
    graph: AppGraph,
    features: Features,
    startTab: Tab,
    pagesAsked: Flow<Destination>,
) {
    val backStack =
        rememberNavBackStack(
            *mutableListOf<NavKey>(Destination.Stations)
                .apply { selectTab(startTab) }
                .toTypedArray(),
        )
    // A tab switched off takes its pages with it: History's while neither of its parts is on, a
    // session's songs while History is off, as Listening is hidden, and a recording's details
    // while Recording is off, as Recordings is. The pages of alarms go with Alarms, not with its
    // tab, as the menu opens them too.
    LaunchedEffect(features) {
        backStack.removeAll {
            it is Destination.History && Tab.History !in features.tabs ||
                it is Destination.Session && !features.history ||
                it is Destination.RecordingDetails && !features.recording ||
                (it == Destination.Alarms || it is Destination.SetAlarm) && !features.alarms
        }
    }
    val navigator = remember(backStack) { BackStackNavigator(backStack) }
    val currentFeatures by rememberUpdatedState(features)
    // Built once: a new provider on each recomposition would recompose the visible screen. Each
    // page carries its tab, from which the move between two pages is chosen ([withTab]), and is
    // told its place on the back stack, which tells it at once whether it is on top.
    val entries =
        remember(graph, navigator) {
            val pages = appEntries(graph, navigator)
            val entries = { key: NavKey ->
                val page = pages(key).withTab(key, currentFeatures.tabOf(key))
                PagePlace.onBackStack(page, key, backStack, navigator::back)
            }
            entries
        }
    val layout = WindowLayout.of(currentWindowAdaptiveInfoV2())
    val pane = layout.pane
    val snackbars = remember { SnackbarHostState() }
    val snackbarRoom = remember { SnackbarRoom() }
    val playerActions = LocalPlayerActions.current
    val addStation = rememberAddStationFrame()
    // Add a station's Search the directory: Stations gives its search bar the focus on each.
    val stationSearches = remember { Channel<Unit>(Channel.CONFLATED) }
    val stationSearchFlow = remember(stationSearches) { stationSearches.receiveAsFlow() }
    val menuActions =
        remember(backStack, navigator, playerActions) {
            AppMenuActions(
                addStation = { navigator.navigate(Destination.AddStation) },
                // From Add a station, the page on top, so Now playing is not open over it.
                searchDirectory = {
                    backStack.selectTab(Tab.Stations)
                    stationSearches.trySend(Unit)
                },
                openAlarms = { navigator.navigate(Destination.Alarms) },
                openSettings = { navigator.navigate(Destination.Settings) },
                openHelp = { navigator.navigate(Destination.Help) },
                openAbout = { navigator.navigate(Destination.About) },
                exit = playerActions::exit,
            )
        }
    // From the player's state at once, so that the mini player is there from the first frame,
    // rather than rising as on the first play; derived, so that only a change of it recomposes.
    val playerState = graph.player.state.collectAsStateWithLifecycle()
    val loaded by remember(playerState) { derivedStateOf { playerState.value.item != null } }

    val playerOpen = backStack.lastOrNull() == Destination.NowPlaying
    // A window with the pane shows Now playing there, never as a page: when the window changes to
    // have the pane, or Now playing is opened there, it leaves the back stack, also from under a
    // page it opened, which Back would otherwise show. A window that loses the pane opens no page;
    // the mini player shows instead.
    val playerStacked = Destination.NowPlaying in backStack
    LaunchedEffect(pane, playerStacked) {
        if (pane && playerStacked) backStack.removeAll { it == Destination.NowPlaying }
    }
    // Recording options opens over Settings, the one page it is opened from, so that Back from it
    // shows Settings, as when it is opened there, and the navigator finds it above Settings.
    PlayerMessages(graph.player, snackbars, recording = features.recording) {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.RecordingOptions)
    }
    TransferMessages(graph.backup, snackbars)
    DatabaseResetMessage(graph.databaseReset, snackbars)
    // The pane shows Now playing already.
    val currentPane by rememberUpdatedState(pane)
    val openPlayer =
        remember(navigator) {
            { if (!currentPane) navigator.navigate(Destination.NowPlaying) }
        }
    LaunchedEffect(pagesAsked, navigator) {
        pagesAsked.collect {
            when {
                it == Destination.NowPlaying -> openPlayer()
                it != Destination.Alarms || currentFeatures.alarms -> navigator.navigate(it)
            }
        }
    }
    AlarmsShortcut(features.alarms)
    val alarmsFrame = viewModel {
        AlarmsFrameViewModel(graph.alarms, graph.alarmControls, graph.settings, graph.backup)
    }
    // While the window is on screen the pages under the one shown keep their state current, so
    // that one coming back shows what changed while it was away (docs/architecture.md).
    AppShown()

    // A tab chosen while Now playing is open closes it as Close does: the tab's page is put under
    // it first, and it leaves on the next frame, so that the navigation library sees a step back
    // and Now playing sinks over the tab's page, already in place (docs/design-system.md, motion).
    var closePlayer by remember { mutableStateOf(false) }
    if (closePlayer) {
        LaunchedEffect(Unit) {
            backStack.removeAll { it == Destination.NowPlaying }
            closePlayer = false
        }
    }

    // The pages drawn now, by content key: a page left stays drawn until its move has ended.
    val onScreen = remember { mutableStateSetOf<Any>() }
    val playerKey = remember(entries) { entries(Destination.NowPlaying).contentKey }
    // Now playing on screen, open or moving: it is drawn over the mini player, which stays where it
    // is beneath it, and the frame keeps its navigation as it was until it has gone.
    val playerShown = playerOpen || playerKey in onScreen
    // Now playing open with nothing else drawn: it covers the mini player, which then goes.
    val playerAlone = playerOpen && onScreen.all { it == playerKey }
    val navigation = !(layout.tabletop && playerShown)
    val bottomBar = !layout.rail && navigation
    val miniPlayer = !pane && !playerAlone
    val selected = features.selectedTab(backStack)
    // A tab tapped while its first page is shown: the page goes back to its top. Not kept for a
    // page that is not collecting, as one still coming in, which shows from where it was.
    val tabReselections = remember {
        MutableSharedFlow<Tab>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    }
    val onSelect = { tab: Tab ->
        if (playerOpen) {
            backStack.selectTabUnderPlayer(tab)
            closePlayer = true
        } else if (backStack.selectTab(tab)) {
            tabReselections.tryEmit(tab)
        }
    }
    // The same choice for the pages, as one lambda that stays the same, so that providing it
    // recomposes nothing.
    val currentSelect by rememberUpdatedState(onSelect)
    val selectTab = remember { { tab: Tab -> currentSelect(tab) } }
    val background = MaterialTheme.colorScheme.surface
    // The height the mini player takes now, which the pages read as they are laid out over it
    // ([PagesAndBars]).
    val miniPlayerHeight = remember { mutableIntStateOf(0) }
    val transition =
        pageTransition<NavKey>(
            distance = with(LocalDensity.current) { SharedAxisDistance.roundToPx() },
            layoutDirection = LocalLayoutDirection.current,
        )
    val preview =
        pagePreview<NavKey>(
            margin = with(LocalDensity.current) { Motion.BackPreviewMargin.roundToPx() },
        )
    val scrim =
        Motion.backPreviewScrim(
            MaterialTheme.colorScheme.scrim,
            dark = background.luminance() <= 0.5f,
        )
    val room =
        PageRoom(
            playerKey = playerKey,
            // Beside a rail the mini player is the lowest part under the pages, and keeps clear of
            // the navigation bar itself; under a bottom bar, the bar does, for every page.
            miniPlayerBelow = loaded && miniPlayer && layout.rail,
            overMiniPlayer = playerShown,
            miniPlayerHeight = miniPlayerHeight,
        )

    CompositionLocalProvider(
        LocalFeatures provides features,
        LocalSelectTab provides selectTab,
        LocalTabReselections provides tabReselections,
        LocalWindowLayout provides layout,
        LocalAppMenuActions provides menuActions,
        LocalAddStation provides addStation,
        LocalAlarmsFrame provides alarmsFrame,
        LocalStationSearches provides stationSearchFlow,
        LocalSnackbarHostState provides snackbars,
        LocalSnackbarRoom provides snackbarRoom,
        LocalLogoLoader provides graph.logos.imageLoader,
        LocalLogoClears provides graph.logos.clears.collectAsStateWithLifecycle().value,
    ) {
        // The message after a station is saved.
        StationSavedMessage(addStation, snackbars)
        AlarmsFrame(
            alarmsFrame,
            snackbars,
            onAlarms =
                backStack.lastOrNull().let {
                    it == Destination.Alarms || it is Destination.SetAlarm
                },
        )
        // Adding and removing a favourite, from any page or the pane, with their question and
        // their messages in the snackbars.
        ProvideFavouriteActions(graph.favourites) {
            // A surface, so pages and their text get the theme's colours, in dark mode too.
            Surface(Modifier.fillMaxSize(), color = background) {
                // Now playing's colour starts at the top of the window, behind the alarm too. Not
                // beside a rail, which has the page's colour, and only the upright player has one.
                val colourAtTop = playerOpen && !layout.rail && !layout.short && !layout.tabletop
                UnderRingingBar(
                    graph.alarmControls,
                    openPlayer,
                    behind =
                        if (colourAtTop) MaterialTheme.colorScheme.primaryContainer else background,
                ) {
                    Row(Modifier.fillMaxSize()) {
                        if (layout.rail && navigation) {
                            // After the page and the mini player for TalkBack, as in the bottom bar
                            // layout. A traversal index orders only traversal groups and what a
                            // reader
                            // stops at, so the rail is made a group for its index to count.
                            Rail(
                                features,
                                selected,
                                onSelect,
                                Modifier.testTag(FrameTags.RAIL).semantics {
                                    isTraversalGroup = true
                                    traversalIndex = 1f
                                },
                            )
                        }
                        PagesAndBars(
                            pagesOverMiniPlayer = playerShown,
                            miniPlayerHeight = miniPlayerHeight,
                            modifier =
                                Modifier.weight(1f)
                                    .then(
                                        if (layout.rail && navigation)
                                            Modifier.consumeWindowInsets(
                                                WindowInsets.safeDrawing.only(
                                                    WindowInsetsSides.Start,
                                                ),
                                            )
                                        else Modifier,
                                    )
                                    .then(
                                        if (pane)
                                            Modifier.consumeWindowInsets(
                                                WindowInsets.safeDrawing.only(
                                                    WindowInsetsSides.End,
                                                ),
                                            )
                                        else Modifier,
                                    ),
                            pages = {
                                Box(
                                    Modifier.testTag(FrameTags.PAGES)
                                        .then(
                                            // Under a bottom bar, or beside the rail above the mini
                                            // player, the pages end above what keeps clear of the
                                            // navigation bar, and so does a message.
                                            if (bottomBar || room.miniPlayerBelow && !playerShown)
                                                Modifier.consumeWindowInsets(
                                                    WindowInsets.systemBars.only(
                                                        WindowInsetsSides.Bottom,
                                                    ),
                                                )
                                            else Modifier,
                                        ),
                                ) {
                                    ProvidePageLayout {
                                        NavDisplay(
                                            backStack = backStack,
                                            onBack = navigator::back,
                                            entryDecorators =
                                                listOf(
                                                    rememberSaveableStateHolderNavEntryDecorator(),
                                                    rememberViewModelStoreNavEntryDecorator(),
                                                    rememberPageNavEntryDecorator(
                                                        background,
                                                        scrim,
                                                        onScreen,
                                                        room,
                                                        leavingPlayer = playerOpen,
                                                        backStack = backStack,
                                                        contentKey = { entries(it).contentKey },
                                                    ),
                                                ),
                                            transitionSpec = transition,
                                            popTransitionSpec = transition,
                                            predictivePopTransitionSpec = preview,
                                            entryProvider = entries,
                                        )
                                    }
                                    // A backup transfer's line, at the top of the pages where there
                                    // is
                                    // no bottom bar to show it on.
                                    if (!bottomBar) {
                                        TransferLine(
                                            graph.backup,
                                            Modifier.align(Alignment.TopCenter)
                                                .windowInsetsPadding(
                                                    WindowInsets.safeDrawing.only(
                                                        WindowInsetsSides.Top +
                                                            WindowInsetsSides.Horizontal,
                                                    ),
                                                ),
                                        )
                                    }
                                    Snackbars(snackbars) {
                                        if (playerOpen) snackbarRoom.aboveBottom else 0
                                    }
                                }
                            },
                            miniPlayer = {
                                if (miniPlayer) {
                                    // It comes and goes with what is loaded, taking its room from
                                    // the
                                    // pages as it rises; under Now playing, as that closes, it is
                                    // there
                                    // at once.
                                    AnimatedVisibility(
                                        visible = loaded,
                                        enter = Motion.riseWithRoom,
                                        exit = Motion.sinkWithRoom,
                                    ) {
                                        MiniPlayerHost(
                                            player = graph.player,
                                            onOpen = openPlayer,
                                            modifier = Modifier.testTag(FrameTags.MINI_PLAYER),
                                            windowInsets = miniPlayerInsets(layout.rail),
                                        )
                                    }
                                }
                            },
                            bottomBar = {
                                if (bottomBar) {
                                    // A backup transfer's line, along the bar's top edge, under the
                                    // mini player and every page.
                                    Box {
                                        BottomBar(features, selected, onSelect)
                                        TransferLine(
                                            graph.backup,
                                            Modifier.align(Alignment.TopCenter),
                                        )
                                    }
                                }
                            },
                        )
                        if (pane) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = MaterialTheme.shapes.extraLarge,
                                modifier =
                                    // From the status bar to the navigation bar; the page beside it
                                    // keeps the gap at its start.
                                    Modifier.fillMaxHeight()
                                        .windowInsetsPadding(
                                            WindowInsets.safeDrawing.only(
                                                WindowInsetsSides.Vertical + WindowInsetsSides.End,
                                            ),
                                        )
                                        .padding(end = Dimens.pageMargin)
                                        .width(PaneWidth)
                                        .testTag(FrameTags.PANE),
                            ) {
                                NowPlayingPane(graph, navigator)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * [content] under the ringing alarm, while one rings ([RingingBar]). The bar keeps clear of the
 * status bar itself, so as much of it as the bar has reached is taken from the content's insets, as
 * the bar opens and closes. [behind] is the colour the page has at its top, which goes on behind
 * the bar and the status bar.
 */
@Composable
private fun UnderRingingBar(
    controls: AlarmControls,
    openPlayer: () -> Unit,
    behind: Color,
    content: @Composable () -> Unit,
) {
    var height by remember { mutableIntStateOf(0) }
    val colour by animateColorAsState(behind, Motion.effects())
    Column {
        // Laid out while nothing rings too, at no height, so that the height is 0 once it has gone.
        Box(Modifier.onSizeChanged { height = it.height }.drawBehind { drawRect(colour) }) {
            RingingBar(controls, openPlayer)
        }
        val reached = with(LocalDensity.current) { height.toDp() }
        Box(Modifier.weight(1f).consumeWindowInsets(PaddingValues(top = reached))) { content() }
    }
}

/**
 * The frame's snackbars, at the bottom of the pages, clear of the system bars and the keyboard, and
 * [aboveBottom] pixels above the pages' bottom edge, where that is higher: above Now playing's
 * controls while it is the page shown ([SnackbarRoom]).
 */
@Composable
private fun BoxScope.Snackbars(state: SnackbarHostState, aboveBottom: () -> Int) {
    val above = with(LocalDensity.current) { aboveBottom().toDp() }
    SnackbarHost(
        hostState = state,
        modifier =
            Modifier.align(Alignment.BottomCenter)
                .padding(bottom = above)
                .consumeWindowInsets(PaddingValues(bottom = above))
                .windowInsetsPadding(WindowInsets.safeDrawing),
        snackbar = { MessageSnackbar(it) },
    )
}

/** How far a page slides in Material's shared X axis. */
private val SharedAxisDistance = 30.dp

/**
 * The pages over the mini player and the bottom bar, in a column: [pages] take the height the
 * others leave, and, with [pagesOverMiniPlayer], the mini player's too, drawn over it and under the
 * bottom bar. Now playing, while on screen, is so laid out the same whether the mini player is
 * there or not, which it is, under it, while it opens and closes; the other pages keep their room
 * above the mini player ([PageRoom]). The mini player is measured before the pages, and its height
 * written to [miniPlayerHeight], which the pages read: state, so that a page is laid out over it
 * again when that height changes, though its own constraints do not.
 */
@Composable
private fun PagesAndBars(
    pagesOverMiniPlayer: Boolean,
    miniPlayerHeight: MutableIntState,
    modifier: Modifier,
    pages: @Composable () -> Unit,
    miniPlayer: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    Layout(listOf(pages, miniPlayer, bottomBar), modifier) { slots, constraints ->
        val (pageSlot, miniPlayerSlot, barSlot) = slots
        val loose = constraints.copy(minHeight = 0)
        val bars = barSlot.map { it.measure(loose) }
        val minis = miniPlayerSlot.map { it.measure(loose) }
        val barHeight = bars.maxOfOrNull { it.height } ?: 0
        val miniHeight = minis.maxOfOrNull { it.height } ?: 0
        miniPlayerHeight.intValue = miniHeight
        val height = constraints.maxHeight
        val pagesHeight =
            (height - barHeight - if (pagesOverMiniPlayer) 0 else miniHeight).coerceAtLeast(0)
        val pagePlaceables = pageSlot.map {
            it.measure(constraints.copy(minHeight = pagesHeight, maxHeight = pagesHeight))
        }
        // Placed in the column's order, so that the mini player and the bar take touches before
        // the pages around them, as a column's later children do; drawn over by the pages only
        // while they reach over the mini player.
        layout(constraints.maxWidth, height) {
            pagePlaceables.forEach { it.place(0, 0, zIndex = if (pagesOverMiniPlayer) 1f else 0f) }
            minis.forEach { it.place(0, height - barHeight - miniHeight) }
            bars.forEach { it.place(0, height - barHeight, zIndex = 2f) }
        }
    }
}

/**
 * The room the frame gives its pages beside the mini player. A page other than Now playing, whose
 * entry has [playerKey], ends above the mini player, also while the pages reach over it
 * ([overMiniPlayer], when it is [miniPlayerHeight] shorter than the pages), and with
 * [miniPlayerBelow] leaves the navigation bar's inset to it.
 */
private class PageRoom(
    val playerKey: Any,
    val miniPlayerBelow: Boolean,
    val overMiniPlayer: Boolean,
    val miniPlayerHeight: IntState,
)

/** Lays the page out [height] pixels shorter than its room, from its top, above the mini player. */
private fun Modifier.aboveMiniPlayer(height: IntState): Modifier =
    layout { measurable, constraints ->
        val room =
            if (constraints.hasBoundedHeight)
                (constraints.maxHeight - height.intValue).coerceAtLeast(0)
            else constraints.maxHeight
        val placeable =
            measurable.measure(
                constraints.copy(minHeight = minOf(constraints.minHeight, room), maxHeight = room),
            )
        layout(placeable.width, constraints.constrainHeight(placeable.height)) {
            placeable.place(0, 0)
        }
    }

/**
 * What the frame gives every page. Each is drawn on [colour], the frame's background: the pages are
 * transparent, so that the frame's background shows, and while one page replaces another both are
 * on screen, which this keeps the one beneath from showing through the empty space of the page on
 * top. Each is a traversal group, so screen readers go through a page's parts in its own order,
 * right to left as well. Each remembers the logos that failed in it ([ProvideFailedLogos]). Each is
 * in [onScreen], by content key, while it is drawn. Each takes its [room] beside the mini player.
 * None under Now playing takes a tap until that has gone: a second tap on its Close would land on
 * the Back of the page it uncovers. And in a back gesture's preview ([pageModifier]), unless the
 * page it leaves is Now playing ([leavingPlayer]), which has a preview of its own, the page being
 * left has its corners rounded as it shrinks, and fades out once the gesture is completed, and the
 * page beneath is dimmed under [scrim], lighter as the gesture goes on. Whether the gesture was
 * completed is told by the [backStack], which it shortens; any other change to it ends the preview,
 * and after a gesture taken back tells its pages apart by the [contentKey] of each destination.
 */
@Composable
private fun rememberPageNavEntryDecorator(
    colour: Color,
    scrim: Color,
    onScreen: MutableSet<Any>,
    room: PageRoom,
    leavingPlayer: Boolean,
    backStack: List<NavKey>,
    contentKey: (NavKey) -> Any,
): NavEntryDecorator<NavKey> {
    val current = rememberUpdatedState(room)
    val preview = rememberBackPreview(onScreen, leavingPlayer, backStack, contentKey)
    val shape = Motion.backPreviewShape
    return remember(colour, scrim, onScreen, shape) {
        NavEntryDecorator { entry ->
            DisposableEffect(entry.contentKey) {
                onScreen += entry.contentKey
                onDispose { onScreen -= entry.contentKey }
            }
            val pageRoom = current.value
            val inPreview = preview.pageModifier(entry.contentKey, shape, scrim)
            val insets =
                if (pageRoom.miniPlayerBelow)
                    Modifier.consumeWindowInsets(
                        WindowInsets.systemBars.only(WindowInsetsSides.Bottom),
                    )
                else Modifier
            Box(
                Modifier.then(
                        when {
                            entry.contentKey == pageRoom.playerKey -> Modifier
                            pageRoom.overMiniPlayer ->
                                Modifier.aboveMiniPlayer(pageRoom.miniPlayerHeight).then(insets)
                            else -> insets
                        },
                    )
                    .fillMaxSize()
                    .then(
                        if (entry.contentKey == pageRoom.playerKey) Modifier
                        else Modifier.notPressedWhile(onScreen) { pageRoom.playerKey in onScreen },
                    )
                    .then(inPreview)
                    .background(colour)
                    .semantics { isTraversalGroup = true },
            ) {
                ProvideFailedLogos { entry.Content() }
            }
        }
    }
}

/** Tags on the frame's parts, for tests. */
internal object FrameTags {
    const val BOTTOM_BAR = "bottom_bar"
    const val RAIL = "rail"
    const val MINI_PLAYER = "mini_player"
    const val PANE = "now_playing_pane"

    /** The area the pages take, above the mini player and the bottom bar. */
    const val PAGES = "pages"
}

/**
 * The insets the mini player's content keeps clear of, its colour reaching under them: at its
 * sides, a navigation bar or a display cut-out there, as on a phone held sideways (beside the rail,
 * the rail has taken the start's); and beside the rail, where it is the lowest part, the navigation
 * bar below it. Under a bottom bar, the bar keeps clear of that. Not the keyboard, which the mini
 * player stays under.
 */
@Composable
private fun miniPlayerInsets(rail: Boolean): WindowInsets {
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    return if (rail) sides.union(WindowInsets.systemBars.only(WindowInsetsSides.Bottom)) else sides
}

/** The width of the Now playing pane. */
private val PaneWidth = 384.dp

/**
 * Material's short navigation bar, its items equal in width. They take their colours at once, as
 * the selection or the colour scheme changes.
 */
@Composable
private fun BottomBar(features: Features, selected: Tab, onSelect: (Tab) -> Unit) {
    ShortNavigationBar(Modifier.testTag(FrameTags.BOTTOM_BAR)) {
        features.tabs.forEach { tab ->
            ShortNavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { TabIcon(features, tab, tab == selected) },
                label = { TabLabel(features, tab) },
            )
        }
    }
}

/**
 * Material's wide navigation rail, collapsed, as its state starts: each item's label under its
 * icon. It fades an item's label to its colour as its selection changes, and as the colours
 * themselves change, so its items are made again for each colour scheme, so that a theme, a mode or
 * Pure black chosen gives them their new colours at once, as the rest of the window
 * (docs/design-system.md, motion). They scroll in a window too short for them all, as on a phone
 * held sideways at large text; Material's rail would leave the last ones out of sight.
 */
@Composable
private fun Rail(features: Features, selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier) {
    val top = Dimens.headerHeight / 2 - railIconMiddle(stringResource(features.label(Tab.Stations)))
    WideNavigationRail(modifier = modifier, contentPadding = PaddingValues()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(top = top),
            verticalArrangement = Arrangement.spacedBy(RailItemSpace),
        ) {
            key(MaterialTheme.colorScheme) {
                features.tabs.forEach { tab ->
                    WideNavigationRailItem(
                        selected = tab == selected,
                        onClick = { onSelect(tab) },
                        icon = { TabIcon(features, tab, tab == selected) },
                        label = { TabLabel(features, tab) },
                        railExpanded = false,
                        modifier = Modifier.heightIn(min = RailItemHeight),
                    )
                }
            }
        }
    }
}

/**
 * The least height of the rail's items, and the space between them, as Material's rail has them.
 */
private val RailItemHeight = 64.dp
private val RailItemSpace = 4.dp

/**
 * How far down its item the middle of an icon of the rail is: Material's item centres the icon's
 * indicator, 32 dp tall, and the item's [label] 4 dp under it in its least height, and grows where
 * they need more. The label is as tall as the user's text size and its script make it.
 */
@Composable
private fun railIconMiddle(label: String): Dp {
    val text = rememberTextMeasurer().measure(label, MaterialTheme.typography.labelMedium)
    val height = with(LocalDensity.current) { text.size.height.toDp() }
    return ((RailItemHeight - 32.dp - 4.dp - height) / 2).coerceAtLeast(0.dp) + 16.dp
}

/**
 * A tab's label, on one line, as the bar's and the rail's items have room for: a label too long for
 * its item at large text ends in an ellipsis, and screen readers get it whole.
 */
@Composable
private fun TabLabel(features: Features, tab: Tab) {
    Text(stringResource(features.label(tab)), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A tab's icon: filled when selected, outlined otherwise. The label names it for TalkBack. */
@Composable
private fun TabIcon(features: Features, tab: Tab, selected: Boolean) {
    Icon(painterResource(features.icon(tab, selected)), contentDescription = null)
}

/**
 * The mini player, reading only what it shows: what is loaded, its status and song, the device it
 * plays on while casting, whether it is recording, and the recorded time only while recording. Once
 * nothing is loaded it keeps showing what was, while it goes.
 */
@Composable
private fun MiniPlayerHost(
    player: RadioPlayer,
    onOpen: () -> Unit,
    modifier: Modifier,
    windowInsets: WindowInsets,
) {
    // From the player's state at once, so that it has its height from its first frame, as when it
    // comes back under Now playing; derived, so that only what it shows recomposes it.
    val playerState = player.state.collectAsStateWithLifecycle()
    val state by remember(playerState) { derivedStateOf { MiniPlayerState(playerState.value) } }
    val current = rememberLastNonNull(state.takeIf { it.item != null }) ?: return
    val item = current.item ?: return
    // Null until the first value arrives, so the timer never shows a time it does not have.
    val recorded =
        if (current.recording) {
            val time by
                remember(player) {
                        player
                            .recordedSoFar()
                            .map<RecordedSoFar, Duration?> { it.time }
                            .distinctUntilChanged()
                    }
                    .collectAsStateWithLifecycle(initialValue = null)
            time
        } else {
            null
        }
    val casting = player.cast.state
    // The device as it is now, read once, so that the mini player does not show it a frame late.
    val castingNow = remember(casting) { casting.value.device }
    val device by
        remember(casting) { casting.map { it.device }.distinctUntilChanged() }
            .collectAsStateWithLifecycle(castingNow)
    MiniPlayer(
        item = item,
        status = current.status,
        song = current.song,
        recorded = recorded,
        onClick = onOpen,
        onPlayPause = player::playOrPause,
        modifier = modifier,
        windowInsets = windowInsets,
        castingTo = castingTo(device, item, current.castSent),
        songArtwork = current.songArtwork,
    )
}

/** What the mini player shows of the player's state. */
private data class MiniPlayerState(
    val item: PlayerItem?,
    val status: PlayerStatus,
    val song: SongState,
    val songArtwork: String?,
    val recording: Boolean,
    val castSent: CastSent?,
) {
    constructor(
        state: PlayerState,
    ) : this(
        state.item,
        state.status,
        state.song,
        state.songArtwork,
        state.recording == RecordingState.InProgress,
        state.castSent,
    )
}

/**
 * Shows the player's messages in snackbars, one at a time, while the app is on screen, and marks
 * each shown once its snackbar has gone (docs/playback.md, messages). One cut short because the app
 * left the screen shows again next time. Those saying that a station's recordings are converted
 * have Settings as their action, which calls [openRecordingOptions], while [recording] is on.
 */
@Composable
private fun PlayerMessages(
    player: RadioPlayer,
    snackbars: SnackbarHostState,
    recording: Boolean,
    openRecordingOptions: () -> Unit,
) {
    val messages = viewModel { PlayerMessagesViewModel(player) }
    OwedMessages(
        messages.message,
        snackbars,
        PlayerMessage::text,
        messages::messageShown,
        actionLabel = { if (recording && it.toldOfConversion) R.string.menu_settings else null },
        onAction = { openRecordingOptions() },
    )
}

/**
 * The logic behind the frame's snackbars for the player's messages: [message] is the one to show
 * next, and [messageShown] marks it shown. The player removes a message it is told of a moment
 * later, since it is stored, so a message marked shown is held back until the player no longer
 * lists it; without that, a second message arriving meanwhile would show the first one again. The
 * frame keeps one for the activity, so a message marked shown stays held back across rotation.
 */
internal class PlayerMessagesViewModel(private val player: RadioPlayer) : ViewModel() {
    /** Messages marked shown that the player still lists. */
    private val shown = MutableStateFlow(emptySet<PlayerMessage>())

    /** The first message the player lists that has not been marked shown, or null. */
    val message: StateFlow<PlayerMessage?> =
        combine(player.messages, shown) { pending, shown -> pending.firstOrNull { it !in shown } }
            // Kept for 5 seconds without a collector, so a rotation does not start it again. Not a
            // page's state (stateForPage): the frame collects it exactly while the app is shown,
            // so the two would start and stop it at the same moments.
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Marks [message] shown; the player forgets it, and so, once it has, does this. */
    fun messageShown(message: PlayerMessage) {
        shown.update { it + message }
        player.messageShown(message)
        // Forgotten once the player has removed it, so that the same message sent later shows.
        viewModelScope.launch {
            player.messages.first { message !in it }
            shown.update { it - message }
        }
    }
}

/**
 * Tells the user once that the database was damaged beyond repair and replaced by an empty one, and
 * what of their data came back (docs/data.md, a damaged database): shows it in a snackbar while the
 * app is on screen, and marks it shown once its snackbar has gone. One cut short because the app
 * left the screen shows again next time.
 */
@Composable
private fun DatabaseResetMessage(reset: DatabaseReset, snackbars: SnackbarHostState) {
    OwedMessages(reset.owed, snackbars, Rescued::message, onShown = { reset.shown() })
}

/** What the reset's message says: what could not be read, and what was kept. */
private val Rescued.message: Int
    get() =
        when (favourites) {
            Kept.All ->
                when (history) {
                    Kept.Some -> R.string.message_data_lost_some_history
                    else -> R.string.message_data_lost_history
                }
            Kept.Some ->
                when (history) {
                    Kept.All -> R.string.message_data_lost_some_favourites
                    Kept.Some -> R.string.message_data_lost_some_of_both
                    Kept.None -> R.string.message_data_lost_some_favourites_and_history
                }
            Kept.None ->
                when (history) {
                    Kept.All -> R.string.message_data_lost_favourites
                    Kept.Some -> R.string.message_data_lost_favourites_and_some_history
                    Kept.None -> R.string.message_data_lost_all
                }
        }

/** The text of each player message. */
private val PlayerMessage.text: Int
    get() =
        when (this) {
            PlayerMessage.LowSpace -> R.string.message_low_space
            PlayerMessage.RecordingNotStarted -> R.string.message_recording_not_started
            PlayerMessage.RecordingLost -> R.string.message_recording_lost
            PlayerMessage.RecordingInterrupted -> R.string.message_recording_interrupted
            PlayerMessage.StoppedAfter6Hours -> R.string.message_stopped_after_6_hours
            PlayerMessage.StoppedAfter12Hours -> R.string.message_stopped_after_12_hours
            PlayerMessage.StoppedAfter24Hours -> R.string.message_stopped_after_24_hours
            PlayerMessage.StoppedAfter48Hours -> R.string.message_stopped_after_48_hours
            PlayerMessage.SdCardNotAvailable -> R.string.message_sd_card_not_available
            PlayerMessage.UsbDriveNotAvailable -> R.string.message_usb_drive_not_available
            PlayerMessage.FolderNotAvailable -> R.string.message_folder_not_available
            PlayerMessage.FormatChangesConverted -> R.string.message_format_changes_converted
            PlayerMessage.ConvertedToOpus -> R.string.message_converted_to_opus
            PlayerMessage.ConvertedToAac -> R.string.message_converted_to_aac
            PlayerMessage.ConvertedToFlac -> R.string.message_converted_to_flac
            PlayerMessage.SettingsReset -> R.string.message_settings_reset
            PlayerMessage.CastingFailed -> R.string.cast_could_not_connect
            PlayerMessage.CastingLost -> R.string.cast_connection_lost
            PlayerMessage.CastingPlaysHere -> R.string.cast_plays_here
            PlayerMessage.CastingThroughPhone -> R.string.cast_through_phone_now
            PlayerMessage.CastingThroughPhoneMetered -> R.string.cast_through_phone_now_metered
        }

/** Whether a player message says that a station's recordings are converted. */
private val PlayerMessage.toldOfConversion: Boolean
    get() =
        when (this) {
            PlayerMessage.FormatChangesConverted,
            PlayerMessage.ConvertedToOpus,
            PlayerMessage.ConvertedToAac,
            PlayerMessage.ConvertedToFlac -> true
            else -> false
        }

/**
 * Sets the status and navigation bar icons dark on light colours and light on dark ones, following
 * the app's mode rather than the phone's. Set again at each change of configuration, at which
 * `enableEdgeToEdge` sets them by the phone's mode.
 */
@Composable
private fun SystemBarIcons() {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    LaunchedEffect(LocalConfiguration.current, light) {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
