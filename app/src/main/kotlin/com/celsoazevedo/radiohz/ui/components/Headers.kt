package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull

/** The top inset and the side insets, which a page's header keeps clear of, as a top bar does. */
private val HeaderInsets: WindowInsets
    @Composable
    get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

/**
 * The page title row of a main page (Stations, Favourites, History): the title, marked as a
 * heading, and the three-dot button that opens the app menu. Use it as the page Scaffold's top bar:
 * it keeps clear of the status bar itself. [actions] go before the three-dot button. While
 * [selection] is given, the [SelectionBar] for it stands in its place, each replacing the other by
 * fade-through in the room of both, so that nothing under the header moves.
 *
 * The buttons keep their size, and the title wraps only between words: when its longest word does
 * not fit beside them, as with large text on a narrow phone, the title is set smaller, just enough
 * for that word to fit.
 */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    selection: Selection? = null,
    actions: @Composable () -> Unit = {},
) {
    OrSelectionBar(selection, modifier) { TitleRow(title, actions) }
}

/**
 * A page's [header], or, while [selection] is given, the [SelectionBar] for it in its place, each
 * replacing the other by fade-through in the room of both.
 */
@Composable
private fun OrSelectionBar(
    selection: Selection?,
    modifier: Modifier,
    header: @Composable () -> Unit,
) {
    // The bar shows what was selected while it fades out.
    val shown = rememberLastNonNull(selection)
    FadeThroughContent(
        selection != null,
        modifier,
        // The room of both, laid out and never placed, once there is a bar to keep room for; hidden
        // from services, which would find the title and the buttons twice.
        room =
            shown?.let {
                {
                    Box(Modifier.clearAndSetSemantics {}) {
                        header()
                        SelectionBar(it)
                    }
                }
            },
    ) { selecting ->
        if (selecting && shown != null) SelectionBar(shown) else header()
    }
}

/** [PageHeader]'s own row: the title, [actions] and the three-dot button. */
@Composable
private fun TitleRow(title: String, actions: @Composable () -> Unit) {
    val style = MaterialTheme.typography.headlineMedium
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .windowInsetsPadding(HeaderInsets)
                .heightIn(min = Dimens.headerHeight)
                .padding(start = Dimens.pageMargin, end = Dimens.iconButtonEnd),
    ) {
        Text(
            text = title,
            style = style,
            autoSize = LongestWordFits(style.fontSize),
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
        MoreOptionsButton()
    }
}

/**
 * What a page's selection bar shows and does (docs/design-system.md, pages): [count] items are
 * selected; [onClose] ends the selection, [onSelectAll] selects every item, and [onAction] removes
 * or deletes those selected, its button the bin (`ic_delete`), labelled [actionLabel] ("Remove from
 * favourites", "Delete"). [more], when given, is what else can be done to them, the sections of a
 * three-dot menu at the bar's end, given the function that closes it.
 */
@Stable
class Selection(
    val count: Int,
    val onClose: () -> Unit,
    val onSelectAll: () -> Unit,
    val actionLabel: String,
    val more: (@Composable (close: () -> Unit) -> List<List<MenuEntry>>)? = null,
    val onAction: () -> Unit,
)

/**
 * The bar that stands in a page's header while items are selected: Close selection, "3 selected",
 * Select all, the [selection]'s action, and its three-dot menu when it has one. It keeps clear of
 * the status bar, as the header does. The count is a polite live region, so that a screen reader
 * says the new count as an item is ticked or unticked; it is set smaller when its longest word does
 * not fit beside the buttons, as a page's title is.
 */
@Composable
fun SelectionBar(selection: Selection, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .windowInsetsPadding(HeaderInsets)
                .heightIn(min = Dimens.headerHeight)
                .padding(start = Dimens.iconButtonEnd, end = Dimens.iconButtonEnd),
    ) {
        IconButton(onClick = selection.onClose, shapes = IconButtonDefaults.shapes()) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.selection_close))
        }
        Spacer(Modifier.width(4.dp))
        val style = MaterialTheme.typography.titleLarge
        Text(
            text = formatCount(LocalResources.current, R.plurals.selection_count, selection.count),
            style = style,
            autoSize = LongestWordFits(style.fontSize),
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = selection.onSelectAll, shapes = IconButtonDefaults.shapes()) {
            Icon(painterResource(R.drawable.ic_select_all), stringResource(R.string.select_all))
        }
        IconButton(onClick = selection.onAction, shapes = IconButtonDefaults.shapes()) {
            Icon(painterResource(R.drawable.ic_delete), selection.actionLabel)
        }
        selection.more?.let { MoreOptionsButton(sections = it) }
    }
}

/**
 * Where a tab inside a page puts its [Selection] for the page's header to show, when the tab is
 * another feature's: History's header shows the Recordings tab's ([ShowSelection]). The page that
 * holds the tabs provides one through [LocalSelectionHost].
 */
@Stable
class SelectionHost {
    /** The selection the tab shown has, or null. */
    var selection by mutableStateOf<Selection?>(null)
        internal set
}

/** The [SelectionHost] of the page around a tab, or null where there is none. */
val LocalSelectionHost = staticCompositionLocalOf<SelectionHost?> { null }

/**
 * Gives [selection], null while nothing is selected, to the page's header through
 * [LocalSelectionHost], for as long as this is composed; nothing where there is no host.
 */
@Composable
fun ShowSelection(selection: Selection?) {
    val host = LocalSelectionHost.current ?: return
    SideEffect { host.selection = selection }
    DisposableEffect(host) { onDispose { host.selection = null } }
}

/**
 * The largest font size, up to [largest], at which a text's longest word fits its width, so that
 * the text wraps only between words.
 */
private data class LongestWordFits(private val largest: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(
        constraints: Constraints,
        text: AnnotatedString,
    ): TextUnit {
        var size = largest
        // A word's width follows the font size in pixels, so each try scales the size by the
        // room the word needs; rounding may leave it a pixel too wide, so it tries again.
        repeat(LONGEST_WORD_TRIES) {
            val word =
                performLayout(constraints, text, size).multiParagraph.intrinsics.minIntrinsicWidth
            if (word <= constraints.maxWidth) return size
            size = (size.toPx() * constraints.maxWidth / word).toSp()
        }
        return size
    }
}

private const val LONGEST_WORD_TRIES = 4

/**
 * The header of a page opened from another one (Settings and its pages, a session's songs): a back
 * button and the title, marked as a heading, then the page's [actions], icon buttons, at its end,
 * as Station details' Edit station. Use it as the page Scaffold's top bar. The title stands at the
 * start, beside the back button, whatever its own direction: a left-to-right licence name in a
 * right-to-left page too. While [selection] is given, the [SelectionBar] for it stands in its
 * place, as in a [PageHeader].
 */
@Composable
fun SubPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    selection: Selection? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    OrSelectionBar(selection, modifier) { BackRow(title, onBack, actions) }
}

/** [SubPageHeader]'s own row: the back button, the title and [actions]. */
@Composable
private fun BackRow(title: String, onBack: () -> Unit, actions: (@Composable () -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .windowInsetsPadding(HeaderInsets)
                .heightIn(min = Dimens.headerHeight)
                // An icon button at the end keeps its icon where the page's margin ends, as the
                // back button does at the start.
                .padding(
                    start = Dimens.iconButtonEnd,
                    end = if (actions != null) Dimens.iconButtonEnd else Dimens.pageMargin,
                ),
    ) {
        IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            // A text aligns to its own start, so one that filled the rest of the row would sit
            // away from the back button when its direction is not the page's.
            modifier =
                Modifier.weight(1f).wrapContentWidth(Alignment.Start).semantics { heading() },
        )
        actions?.invoke()
    }
}

/**
 * The Scaffold's padding but its bottom: a page applies it to its list as padding, so that nothing
 * the list scrolls is drawn behind the header, and gives the list the bottom alone as content
 * padding, to scroll behind the navigation bar (docs/design-system.md, pages).
 */
@Composable
fun PaddingValues.withoutBottom(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        top = calculateTopPadding(),
        end = calculateEndPadding(direction),
    )
}

/**
 * The height at the foot of a page's list that what is under the page takes, as the navigation bar
 * beside a rail: the list runs on behind it, to the window's edge, and keeps its last item that far
 * clear of it, as its end padding. A page gives it to the lists in it that are not drawn by the
 * page itself, as Stations' grids and History's tabs; one that draws its own list takes it from the
 * Scaffold's padding.
 */
val LocalPageEnd = compositionLocalOf { 0.dp }

/**
 * A page's [content] in the Scaffold's [padding], which gives what scrolls in it the foot of the
 * page: the height its lists keep clear at their end ([LocalPageEnd]), and how far up a row is
 * scrolled as the keyboard's focus reaches it, over what is under the page and not behind it, and
 * [ringRoom] clear of the list's edges, for items whose focus ring is outside them.
 */
@Composable
fun WithPageEnd(
    padding: PaddingValues,
    ringRoom: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val end = padding.calculateBottomPadding()
    val usual = LocalBringIntoViewSpec.current
    val (hidden, ring) = with(LocalDensity.current) { end.toPx() to ringRoom.toPx() }
    val aboveTheEnd =
        remember(usual, hidden, ring) {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(
                    offset: Float,
                    size: Float,
                    containerSize: Float,
                ) =
                    usual.calculateScrollDistance(
                        offset - ring,
                        size + 2 * ring,
                        containerSize - hidden,
                    )
            }
        }
    CompositionLocalProvider(
        LocalPageEnd provides end,
        LocalBringIntoViewSpec provides aboveTheEnd,
        content = content,
    )
}

/**
 * A page that scrolls as one column, in the Scaffold's [padding]: it is clipped at the header's
 * lower edge, runs on behind the navigation bar, to the window's edge, and ends clear of the bar,
 * with [Dimens.groupsEnd] under its last group.
 */
@Composable
fun Modifier.scrollingPage(padding: PaddingValues): Modifier =
    fillMaxSize()
        .padding(padding.withoutBottom())
        .verticalScroll(rememberScrollState())
        .padding(bottom = padding.calculateBottomPadding() + Dimens.groupsEnd)

/**
 * The header of a section that opens a full list: its title, marked as a heading, and an arrow;
 * tapping the header calls [onClick], which TalkBack says shows all, or does what [actionLabel]
 * says ("Show all genres"). Stations uses it for its home sections, its genres and its countries.
 * It stands over a group's [GroupItem]s, in line with the text inside the group, as a [GroupHeader]
 * over a group does.
 */
@Composable
fun SectionHeader(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String = stringResource(R.string.show_all),
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .itemClickable(
                    onClick = onClick,
                    onClickLabel = actionLabel,
                    // As wide as the group under it.
                    ringShape =
                        RingShape(
                            corner = 16.dp,
                            sides = LocalWindowLayout.current.groupMargin,
                        ),
                )
                .semantics(mergeDescendants = true) { heading() }
                .heightIn(min = 48.dp)
                .padding(
                    horizontal = Dimens.pageMargin + LocalWindowLayout.current.groupMargin,
                    vertical = 8.dp,
                ),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(R.drawable.ic_arrow_forward),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * A heading over a group of rows, in the accent colour, marked as a heading: the day headings in
 * History ("Today"), "Saved" in Recordings, and the groups of Settings and Appearance. [overGroup],
 * over a [Group] or [GroupItem]s, puts it in line with the text inside the group.
 */
@Composable
fun GroupHeader(text: String, modifier: Modifier = Modifier, overGroup: Boolean = false) {
    val inset =
        if (overGroup) Dimens.pageMargin + LocalWindowLayout.current.groupMargin
        else Dimens.pageMargin
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { heading() }
                .padding(
                    start = inset,
                    end = inset,
                    top = 12.dp,
                    bottom = 4.dp,
                ),
    )
}
