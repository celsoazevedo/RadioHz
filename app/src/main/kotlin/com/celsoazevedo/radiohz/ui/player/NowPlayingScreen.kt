package com.celsoazevedo.radiohz.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.ui.components.EmptyState
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarRoom
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.SnackbarRoom
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.identity
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.LocalPagePlace
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import kotlin.math.roundToInt

/**
 * The tag on the root of Now playing, as a page and as the pane, by which the frame's tests find
 * it.
 */
internal val NOW_PLAYING_TAG = Destination.NowPlaying.toString()

/**
 * Now playing as a page (docs/features/player.md, window sizes), on every window without the pane:
 * one column on compact and medium windows, two columns on short windows whatever their width, and
 * split at the fold in the tabletop posture. The close button, Back and a swipe down return to the
 * page underneath. When nothing is loaded, as after the notification's Stop, it shows the empty
 * state under its close button.
 */
@Composable
fun NowPlayingScreen(
    model: NowPlayingViewModel,
    navigator: Navigator,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val sleepTimerOpen = rememberSaveable { mutableStateOf(false) }
    val menuOpen = rememberSaveable { mutableStateOf(false) }
    val castSheet = rememberCastSheet(model.cast)
    // A pane title, as a Material sheet has, so that screen readers announce the page as it opens.
    val title = stringResource(R.string.player_now_playing)
    val controlsPlaced = rememberControlsPlaced()
    // Full size from the first frame, before the state arrives, so that it slides in from the
    // bottom of the window rather than from a height of none.
    Column(
        modifier
            .fillMaxSize()
            .testTag(NOW_PLAYING_TAG)
            .semantics { paneTitle = title }
            .swipeToClose()
            .onPlaced { controlsPlaced.page = it },
    ) {
        val current = state ?: return@Column
        SideEffect { controlsPlaced.loaded = current.item != null }
        val layout = LocalWindowLayout.current
        val insets = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        ForWhatIsLoaded(current, Modifier.fillMaxSize()) { shown ->
            val item = shown.item
            if (item == null) {
                Column(insets) {
                    TopBar(shown, menuOpen, navigator, castSheet)
                    NothingPlaying(Modifier.fillMaxSize())
                }
            } else {
                val parts =
                    PlayerParts(
                        item,
                        shown,
                        model,
                        announceSong = true,
                        sleepTimerOpen,
                        menuOpen,
                        castSheet,
                        LocalFeatures.current,
                    ) {
                        openTracks(navigator, item)
                    }
                CompositionLocalProvider(LocalControlsPlaced provides controlsPlaced) {
                    when {
                        layout.tabletop -> TabletopPlayer(parts, navigator, insets)
                        layout.short -> TwoColumnPlayer(parts, navigator, insets)
                        else -> ColumnPlayer(parts, navigator, layout.width != WidthClass.Compact)
                    }
                }
            }
        }
    }
    // Above the layouts, as the sheets' open states, so that what is chosen in them stays as it is
    // when the window changes from one layout to another.
    SleepTimerSheetWhenOpen(state, model, navigator, sleepTimerOpen)
    CastSheetWhenOpen(state, model, castSheet)
}

/**
 * Now playing in the pane on the right of expanded windows that are not short: headed "Now
 * playing", with the player's menu and no close button. Before anything has been loaded it shows
 * the empty state. The frame draws the pane's container; this draws no background of its own.
 */
@Composable
fun NowPlayingPaneContent(model: NowPlayingViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val sleepTimerOpen = rememberSaveable { mutableStateOf(false) }
    val menuOpen = rememberSaveable { mutableStateOf(false) }
    val castSheet = rememberCastSheet(model.cast)
    val current = state ?: return
    Column(Modifier.fillMaxSize().testTag(NOW_PLAYING_TAG)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = Dimens.headerHeight)
                    .padding(start = Dimens.pageMargin, end = Dimens.iconButtonEnd),
        ) {
            Text(
                text = stringResource(R.string.player_now_playing),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            CastButton(castSheet, current)
            PlayerMenu(current.item, menuOpen, navigator)
        }
        ForWhatIsLoaded(current, Modifier.fillMaxSize()) { shown ->
            val item = shown.item
            if (item == null) {
                NothingPlaying(Modifier.fillMaxSize())
            } else {
                val parts =
                    PlayerParts(
                        item,
                        shown,
                        model,
                        announceSong = false,
                        sleepTimerOpen,
                        menuOpen,
                        castSheet,
                        LocalFeatures.current,
                    ) {
                        openTracks(navigator, item)
                    }
                PlayerArrangement(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Dimens.pageMargin),
                    artwork = { Artwork(parts, Modifier) },
                    place = ArtworkPlace.UnderTheHeader,
                ) {
                    ForEachStation(
                        parts,
                        Alignment.BottomCenter,
                        Modifier.testTag(PLAYER_STATION_TAG),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(bottom = Dimens.pageMargin)) {
                            Details(it, ControlSize.Regular, Alignment.CenterHorizontally)
                        }
                    }
                }
            }
        }
    }
    SleepTimerSheetWhenOpen(current, model, navigator, sleepTimerOpen)
    CastSheetWhenOpen(current, model, castSheet)
}

/**
 * Tells the frame's snackbars to keep above the player's controls on the page, which are at its
 * bottom ([SnackbarRoom]): [place] reports where the controls are, within the [page] they are on,
 * while something is [loaded]. With nothing loaded the page has no controls, and so it keeps no
 * room, even while the last controls fade out. It reports nothing once the page has gone. In the
 * pane, which is not a page, there is none.
 */
private class ControlsPlaced(private val room: SnackbarRoom?) {
    var page: LayoutCoordinates? = null

    var loaded = false
        set(value) {
            field = value
            if (!value) room?.aboveBottom = 0
        }

    fun place(controls: LayoutCoordinates) {
        val page = page?.takeIf { it.isAttached } ?: return
        if (!loaded || !controls.isAttached || room == null) return
        val top = page.localBoundingBoxOf(controls, clipBounds = false).top
        room.aboveBottom = (page.size.height - top).roundToInt().coerceAtLeast(0)
    }
}

@Composable
private fun rememberControlsPlaced(): ControlsPlaced {
    val room = LocalSnackbarRoom.current
    val placed = remember(room) { ControlsPlaced(room) }
    DisposableEffect(room) { onDispose { room?.aboveBottom = 0 } }
    return placed
}

/** The page's [ControlsPlaced], or null in the pane. */
private val LocalControlsPlaced = staticCompositionLocalOf<ControlsPlaced?> { null }

/** [ControlsAndRecording], reported to the page's [ControlsPlaced] where it is placed. */
@Composable
private fun PlacedControls(parts: PlayerParts, size: ControlSize, alignment: Alignment.Horizontal) {
    val placed = LocalControlsPlaced.current
    Box(
        if (placed == null) Modifier else Modifier.onGloballyPositioned { placed.place(it) },
    ) {
        ControlsAndRecording(parts, size, alignment)
    }
}

/** Opens History › Tracks filtered to the loaded station. */
private fun openTracks(navigator: Navigator, item: PlayerItem) {
    val station = (item as? PlayerItem.LiveStation)?.station ?: return
    navigator.navigate(Destination.History(HistoryTab.Tracks, station.id))
}

/** "Nothing is playing" and "Choose a station to start listening." */
@Composable
private fun NothingPlaying(modifier: Modifier) {
    EmptyState(
        message = stringResource(R.string.player_nothing_playing),
        detail = stringResource(R.string.player_choose_station),
        modifier = modifier,
    )
}

/**
 * The top bar of the page, at least [height] tall: the close button, which goes back with
 * [navigator], the Cast button, which opens [castSheet], and the player's menu for what is loaded
 * in [state], open while [menuOpen] is true.
 */
@Composable
private fun TopBar(
    state: NowPlayingState,
    menuOpen: MutableState<Boolean>,
    navigator: Navigator,
    castSheet: CastSheetState,
    height: Dp = Dimens.headerHeight,
) {
    // A second tap, as the page sinks, would leave the page under it too.
    val place = LocalPagePlace.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = height).padding(horizontal = 4.dp),
    ) {
        IconButton(
            onClick = { if (place.onTop) navigator.back() },
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_down),
                contentDescription = stringResource(R.string.player_close),
            )
        }
        Spacer(Modifier.weight(1f))
        CastButton(castSheet, state)
        PlayerMenu(state.item, menuOpen, navigator)
    }
}

/**
 * Compact and medium windows: the top bar and the artwork over the player's colour, fading into the
 * page, then the station, the song and the controls at the bottom, centred and narrower on medium
 * windows. On those, [wide], the artwork and the rest stand together as one group, centred under
 * the top bar, when the window is taller than the artwork at its largest needs, as a tablet held
 * upright. Only the top bar's icons sit on the colour, in the colour's own text role; the text
 * below is on the page's colour.
 */
@Composable
private fun ColumnPlayer(parts: PlayerParts, navigator: Navigator, wide: Boolean) {
    val colours = MaterialTheme.colorScheme
    PlayerArrangement(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                ),
            ),
        backdrop = {
            Box(
                Modifier.background(
                    Brush.verticalGradient(listOf(colours.primaryContainer, colours.surface)),
                ),
            )
        },
        top = {
            Box(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
            ) {
                CompositionLocalProvider(LocalContentColor provides colours.onPrimaryContainer) {
                    TopBar(parts.state, parts.menuOpen, navigator, parts.castSheet)
                }
            }
        },
        artwork = { Artwork(parts, Modifier) },
        place = if (wide) ArtworkPlace.WithTheRest else ArtworkPlace.InTheSpace,
    ) {
        ForEachStation(parts, Alignment.BottomCenter, Modifier.testTag(PLAYER_STATION_TAG)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier.widthIn(max = if (wide) 440.dp else Dp.Infinity)
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            ) {
                Details(it, ControlSize.Regular, Alignment.CenterHorizontally)
            }
        }
    }
}

/**
 * Short windows, as a phone held sideways: the artwork on one side, and beside it the top bar at
 * the top and the station, the song and the controls at the bottom.
 */
@Composable
private fun TwoColumnPlayer(parts: PlayerParts, navigator: Navigator, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The artwork keeps to the height, and leaves at least two thirds of the width.
        val side = min(min(212.dp, maxHeight - 32.dp), maxWidth / 3).coerceAtLeast(0.dp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize().padding(start = 8.dp, end = 16.dp),
        ) {
            Artwork(parts, Modifier.padding(end = 24.dp).size(side))
            PlayerArrangement(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                // As low as its buttons, to leave the short window's height to the rest.
                top = {
                    TopBar(parts.state, parts.menuOpen, navigator, parts.castSheet, height = 48.dp)
                },
            ) {
                ForEachStation(
                    parts,
                    Alignment.BottomCenter,
                    Modifier.testTag(PLAYER_STATION_TAG),
                ) {
                    Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 16.dp)) {
                        Details(it, ControlSize.Small, Alignment.Start)
                    }
                }
            }
        }
    }
}

/** The least room kept above and below the artwork. */
private val ArtworkGap = 4.dp

/** The smallest the artwork gets before the player scrolls: still large enough to read. */
private val SmallestArtwork = 96.dp

/**
 * The largest the artwork gets on the page, and never more than two thirds of the player's width.
 */
private val LargestArtwork = 320.dp

/** Where [PlayerArrangement] puts the artwork, and how large it gets. */
private enum class ArtworkPlace {
    /**
     * Centred in the space between the top and the bottom, up to [LargestArtwork] and two thirds of
     * the width.
     */
    InTheSpace,

    /** As large, but standing right above the bottom, the two centred together in the height. */
    WithTheRest,

    /**
     * Right under the header, in line with the first of the page beside it, and as wide as the text
     * below it (docs/design-system.md, the shared lines).
     */
    UnderTheHeader,
}

/**
 * How Now playing is arranged in one column, on the page, in its centred column, in the pane and
 * beside the artwork on short windows (docs/features/player.md): [top] at the top; [bottom], the
 * station, the song and the controls, at the bottom, growing upwards as its text takes more lines,
 * so the controls keep their place; and [artwork] in the space left between, at its [place], as
 * large as fits up to that place's largest. [ArtworkPlace.WithTheRest] splits the room the artwork
 * leaves once it is at its largest above it and below [bottom], so that the two stand together in
 * the middle of the space under [top] rather than apart. They are centred for the height [bottom]
 * first has at the size given, and keep the room below it as its text takes more lines or fewer, so
 * that the controls keep their place and the artwork moves, as it does elsewhere. [backdrop] fills
 * the space behind [top] and the artwork, down to [bottom]. Each slot is a single layout, or none.
 *
 * It fills the height its scrolling parent gives as a minimum. When that is too short for the
 * artwork at [SmallestArtwork] and the rest, it takes the height it needs, and its parent scrolls;
 * the controls then follow the text, as they must.
 */
@Composable
private fun PlayerArrangement(
    modifier: Modifier,
    backdrop: @Composable () -> Unit = {},
    top: @Composable () -> Unit = {},
    artwork: @Composable () -> Unit = {},
    place: ArtworkPlace = ArtworkPlace.InTheSpace,
    bottom: @Composable () -> Unit,
) {
    val centredFor = remember { CentredFor() }
    Layout(listOf(backdrop, top, artwork, bottom), modifier) { slots, constraints ->
        val (backdrops, tops, artworks, bottoms) = slots
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val topPlaceables = tops.map { it.measure(loose) }
        val bottomPlaceables = bottoms.map { it.measure(loose) }
        val topHeight = topPlaceables.maxOfOrNull { it.height } ?: 0
        val bottomHeight = bottomPlaceables.maxOfOrNull { it.height } ?: 0
        val underTheHeader = place == ArtworkPlace.UnderTheHeader
        // Under the header it starts right there, and the chip and the name have room between them.
        val gap = if (artworks.isEmpty() || underTheHeader) 0 else ArtworkGap.roundToPx()
        val room =
            (constraints.minHeight - topHeight - bottomHeight - 2 * gap).coerceAtLeast(
                minOf(SmallestArtwork.roundToPx(), width * 2 / 3),
            )
        // As wide as the page allows, so that a chip wider than the logo, as with large text on a
        // small phone, keeps its label on one line. Under the header the logo itself is as wide as
        // the room, so its height is its own: the chip reaches below it.
        val artworkPlaceables = artworks.map {
            if (underTheHeader) {
                it.measure(Constraints(maxWidth = width, maxHeight = room))
            } else {
                val side = minOf(room, LargestArtwork.roundToPx(), width * 2 / 3)
                it.measure(Constraints(maxWidth = width, minHeight = side, maxHeight = side))
            }
        }
        val side = artworkPlaceables.maxOfOrNull { it.height } ?: 0
        val height = maxOf(constraints.minHeight, topHeight + side + 2 * gap + bottomHeight)
        val space = height - topHeight - bottomHeight
        // With the rest, the room the artwork leaves goes half above it and half below the bottom,
        // the artwork keeping its gap above the bottom.
        val below =
            if (place == ArtworkPlace.WithTheRest) {
                val free = space - side - 2 * gap
                ((free + bottomHeight - centredFor.bottom(constraints, bottomHeight)) / 2).coerceIn(
                    0,
                    free,
                )
            } else {
                0
            }
        val bottomTop = height - below - bottomHeight
        val artworkTop =
            when (place) {
                ArtworkPlace.InTheSpace -> topHeight + (space - side) / 2
                ArtworkPlace.WithTheRest -> bottomTop - gap - side
                ArtworkPlace.UnderTheHeader -> topHeight
            }
        val backdropPlaceables = backdrops.map { it.measure(Constraints.fixed(width, bottomTop)) }
        layout(width, height) {
            backdropPlaceables.forEach { it.placeRelative(0, 0) }
            topPlaceables.forEach { it.placeRelative(0, 0) }
            artworkPlaceables.forEach { it.placeRelative((width - it.width) / 2, artworkTop) }
            bottomPlaceables.forEach { it.placeRelative((width - it.width) / 2, bottomTop) }
        }
    }
}

/**
 * The height of [PlayerArrangement]'s bottom that its group is centred for: the first it has at a
 * size, kept until the size changes.
 */
private class CentredFor {
    private var size: Constraints? = null
    private var height = 0

    fun bottom(constraints: Constraints, bottomHeight: Int): Int {
        if (constraints != size) {
            size = constraints
            height = bottomHeight
        }
        return height
    }
}

/**
 * The tabletop posture: the artwork, the station and the song in the upper half, above the fold;
 * the controls, the recording line and a link to the songs played on the station in the lower half.
 * There is no navigation while the player is open.
 */
@Composable
private fun TabletopPlayer(parts: PlayerParts, navigator: Navigator, modifier: Modifier) {
    val wide = LocalWindowLayout.current.width != WidthClass.Compact
    Column(modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            TopBar(parts.state, parts.menuOpen, navigator, parts.castSheet)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.padding(
                        start = if (wide) 40.dp else 16.dp,
                        end = if (wide) 40.dp else 16.dp,
                        bottom = 16.dp,
                    ),
            ) {
                Artwork(parts, Modifier.size(if (wide) 236.dp else 120.dp))
                Spacer(Modifier.width(if (wide) 36.dp else 16.dp))
                ForEachStation(
                    parts,
                    Alignment.CenterStart,
                    Modifier.weight(1f).testTag(PLAYER_STATION_TAG),
                ) {
                    Column { StationAndSong(it) }
                }
            }
        }
        ForEachStation(parts, Alignment.TopCenter, Modifier.weight(1f).fillMaxWidth()) {
            TabletopControls(it)
        }
    }
}

/** The lower half of the tabletop posture: the controls and what is under them. */
@Composable
private fun TabletopControls(parts: PlayerParts) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Play or Pause sits in the middle of the half and the rest under it, so the link,
        // which takes more lines for a longer station name, does not move the controls.
        val above = ((maxHeight - ControlSize.Large.buttons.playHeight) / 2).coerceAtLeast(16.dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = above, end = 16.dp, bottom = 16.dp),
        ) {
            PlacedControls(parts, ControlSize.Large, Alignment.CenterHorizontally)
            val openTracks = parts.onOpenTracks
            if (parts.liveStation != null && openTracks != null) {
                Spacer(Modifier.height(8.dp))
                SongsPlayedLink(parts.station.name, openTracks)
            }
        }
    }
}

/** The station, the song, the status, the controls and the recording line, in one column. */
@Composable
private fun Details(
    parts: PlayerParts,
    size: ControlSize,
    alignment: Alignment.Horizontal,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        Column(Modifier.fillMaxWidth()) { StationAndSong(parts) }
        Spacer(Modifier.height(if (size == ControlSize.Small) 8.dp else 16.dp))
        PlacedControls(parts, size, alignment)
    }
}

/**
 * [content] for [state], the whole player for what is loaded, faded through in place when a saved
 * recording is loaded in place of a station, or another recording, or the reverse, or when nothing
 * is any more: everything in it changes then, so it goes as a whole and what replaces it comes as a
 * whole, each laid out in its own place, and nothing moves. One station in place of another, as one
 * played from the page beside the pane, keeps the player: its artwork fades into the next, and the
 * rest is replaced by [ForEachStation]. A change of what the same item shows is left to the parts
 * themselves.
 */
@Composable
private fun ForWhatIsLoaded(
    state: NowPlayingState,
    modifier: Modifier,
    content: @Composable (NowPlayingState) -> Unit,
) {
    FadeThroughContent(
        state,
        modifier,
        contentKey = {
            val item = it.item
            if (item is PlayerItem.LiveStation) PlayerItem.LiveStation::class else item?.identity
        },
        content = content,
    )
}

/**
 * [content] for the station of [parts], under or beside the artwork, faded through as a whole when
 * another station is loaded, so that one station's name never shows with another's song. Each is
 * placed by [alignment], and a next one of another height changes the room steadily from there
 * ([Modifier.settlesHeight]), so that the artwork moves with it, as it does for a song of more
 * lines, and never jumps.
 */
@Composable
private fun ForEachStation(
    parts: PlayerParts,
    alignment: Alignment,
    modifier: Modifier = Modifier,
    content: @Composable (PlayerParts) -> Unit,
) {
    FadeThroughContent(
        parts,
        modifier.settlesHeight(parts.item.identity, alignment),
        contentKey = { it.item.identity },
        alignment = alignment,
        content = content,
    )
}
