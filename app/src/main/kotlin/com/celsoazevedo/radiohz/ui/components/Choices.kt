package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabIndicatorScope
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.KeptRoom
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.WithFocusRing
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/**
 * One choice among several: a radio button, [label], and [detail] under it when given. The whole
 * row chooses it, and TalkBack reads it as a radio button, selected or not. The rows of one choice
 * go in one `selectableGroup()`: Stations' filters, Settings › Country and Language. With
 * [detailChanges] the detail, a value that changes while the row is shown (Automatic's country),
 * changes in place as a [ListRow]'s `supportingChanges` does. With [labelLocale] the label is
 * marked as text in that language, as a language named in itself is (Settings › Language).
 */
@Composable
fun ChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    detailChanges: Boolean = false,
    labelLocale: Locale? = null,
) {
    // In a group the choice made is highlighted, its radio button in the highlight's own colour.
    val highlighted = selected && LocalInGroup.current
    ListRow(
        headline = label,
        headlineLocale = labelLocale,
        supporting = detail,
        supportingChanges = detailChanges,
        selected = highlighted,
        leading = {
            RadioButton(
                selected = selected,
                onClick = null,
                colors =
                    if (highlighted) {
                        RadioButtonDefaults.colors(
                            selectedColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    } else {
                        RadioButtonDefaults.colors()
                    },
            )
        },
        onClick = onClick,
        modifier = modifier.radioButton(selected),
    )
}

/** Reads a row that is one choice of several as a radio button, [selected] or not. */
internal fun Modifier.radioButton(selected: Boolean): Modifier = semantics {
    role = Role.RadioButton
    this.selected = selected
}

/**
 * A chip naming a filter that is set, such as the station History › Tracks is filtered to, with a
 * close mark. Tapping it calls [onRemove]. TalkBack reads it as a button named [label], with no
 * checked state, and offers "Clear filter" as its action.
 */
@Composable
fun RemovableChip(label: String, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val removeLabel = stringResource(R.string.clear_filter)
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label) },
        // Material's input chip gives the look; its semantics, a check box that is selected, are
        // replaced on its own node by a button with a named action.
        modifier =
            modifier.clearAndSetSemantics {
                role = Role.Button
                text = AnnotatedString(label)
                onClick(label = removeLabel) {
                    onRemove()
                    true
                }
            },
        trailingIcon = {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = null,
                modifier = Modifier.size(InputChipDefaults.IconSize),
            )
        },
    )
}

/**
 * Tabs inside a page, such as History's Listening, Tracks and Recordings: the selected one is
 * underlined in the accent colour. The tabs share the width when every label keeps its words whole
 * in its share; otherwise, as at large text sizes, each takes the width of its label and the row
 * scrolls, so a word is never broken. Given [position], the tab the content shows, with a fraction
 * while it moves between two (a pager's page and offset), the underline follows it, read as the row
 * is laid out; otherwise it moves to the [selected] tab as Material's tabs do.
 */
@Composable
fun PageTabs(
    titles: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    position: (() -> Float)? = null,
) {
    // A row of another number of tabs is a new row: in the old one, a tab past the new titles' end
    // would be drawn again with them before the row drops it, and fail.
    key(titles.size) {
        val tab =
            @Composable { index: Int ->
                // Clear of the underline and of the line under the tabs, drawn over them.
                WithFocusRing(RingShape(corner = 12.dp, sides = 4.dp, ends = 4.dp)) { interactions
                    ->
                    Tab(
                        selected = index == selected,
                        onClick = { onSelect(index) },
                        selectedContentColor = MaterialTheme.colorScheme.primary,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        interactionSource = interactions,
                    ) {
                        Text(
                            text = titles[index],
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                        )
                    }
                }
            }
        val tabs = @Composable { titles.indices.forEach { tab(it) } }
        // Material's own underline, as its tab rows draw it by default, at [position] if given.
        val indicator: @Composable TabIndicatorScope.() -> Unit = {
            TabRowDefaults.PrimaryIndicator(
                modifier =
                    if (position == null)
                        Modifier.tabIndicatorOffset(selected, matchContentSize = true)
                    else tabIndicatorAt(position, selected),
                width = Dp.Unspecified,
            )
        }
        SideBySideOrElse(
            count = titles.size,
            item = tab,
            gap = 0.dp,
            modifier = modifier,
            sideBySide = {
                PrimaryTabRow(selectedTabIndex = selected, indicator = indicator, tabs = tabs)
            },
            // From the edges, as the tabs side by side are: Material's 52 dp at the start would
            // push tabs that fit out of view, and make the row scroll for them.
            otherwise = {
                PrimaryScrollableTabRow(
                    selectedTabIndex = selected,
                    edgePadding = 0.dp,
                    indicator = indicator,
                    tabs = tabs,
                )
            },
        )
    }
}

/**
 * Places the underline under the tab at [position], between two tabs for a fraction: its centre and
 * width taken that far from the one tab's to the next's. At a whole tab it lies where Material's
 * `tabIndicatorOffset(tab, matchContentSize = true)` leaves it: centred in the tab, the width of
 * its label. Both of Material's tab rows centre the underline in the [selected] tab's width, the
 * fixed row by stretching it to the tab and the scrollable row as it places it, so it is placed
 * half that width before its centre: between tabs of different widths, as in the scrollable row, it
 * then does not jump when the selected tab changes halfway.
 */
private fun TabIndicatorScope.tabIndicatorAt(position: () -> Float, selected: Int): Modifier =
    Modifier.tabIndicatorLayout { measurable, constraints, tabs ->
        if (tabs.isEmpty()) return@tabIndicatorLayout layout(0, 0) {}
        val at = position().coerceIn(0f, tabs.lastIndex.toFloat())
        val from = tabs[floor(at).toInt()]
        val to = tabs[ceil(at).toInt()]
        val fraction = at - floor(at)
        val width = lerp(from.contentWidth, to.contentWidth, fraction).roundToPx()
        val centre = lerp(from.left + from.width / 2, to.left + to.width / 2, fraction)
        val start = (centre - tabs[selected.coerceIn(tabs.indices)].width / 2).roundToPx()
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(placeable.width, placeable.height) {
            placeable.place(if (layoutDirection == LayoutDirection.Ltr) start else -start, 0)
        }
    }

/**
 * Shows [sideBySide] when each of [count] items, drawn by [item] and given an equal share of the
 * width less a [gap] between neighbours, keeps its words whole; otherwise shows [otherwise]. An
 * item's minimum intrinsic width is that of its widest word, so it keeps its words whole when that
 * fits its share. The items drawn for this are measured but never placed, and have no semantics.
 */
@Composable
internal fun SideBySideOrElse(
    count: Int,
    item: @Composable (index: Int) -> Unit,
    gap: Dp,
    modifier: Modifier,
    sideBySide: @Composable () -> Unit,
    otherwise: @Composable () -> Unit,
) {
    SubcomposeLayout(modifier.fillMaxWidth()) { constraints ->
        val probes =
            subcompose(PROBES) {
                repeat(count) { Box(Modifier.clearAndSetSemantics {}) { item(it) } }
            }
        val share = (constraints.maxWidth - gap.roundToPx() * (count - 1)) / count
        val fits = probes.all { it.minIntrinsicWidth(Constraints.Infinity) <= share }
        val shown =
            subcompose(fits) { if (fits) sideBySide() else otherwise() }
                .map { it.measure(constraints.copy(minHeight = 0)) }
        val height = constraints.constrainHeight(shown.maxOfOrNull { it.height } ?: 0)
        layout(constraints.maxWidth, height) { shown.forEach { it.placeRelative(0, 0) } }
    }
}

/** The slot of [SideBySideOrElse]'s measured items. */
private const val PROBES = "probes"

/**
 * The line over a sortable list (Favourites, Stations' search results): the sort button, showing
 * the current sort ([sorts]`[selected]`) and opening a menu of [sorts] with a tick on the current
 * one; then [count], when given, such as "12 stations"; then [trailing], such as the list or grid
 * switch. When the button and the count do not fit side by side, as at large text sizes, the count
 * goes under the button, so that the button keeps its words whole. TalkBack reads the button as
 * what it does, "Sort: Your order", and whether its menu is open ([opensMenu]), and the menu's
 * sorts as one group of radio buttons with the current one selected.
 */
@Composable
fun SortLine(
    sorts: List<String>,
    selected: Int,
    onSort: (Int) -> Unit,
    count: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.sort_by, sorts[selected])
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(start = 8.dp, end = Dimens.iconButtonEnd),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Box {
                TextButton(
                    onClick = { open = true },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.TextButtonContentPadding,
                    modifier = Modifier.opensMenu(open) { open = it },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_sort),
                        contentDescription = null,
                        Modifier.size(18.dp),
                    )
                    // The label is on the text, read in place of it: on the button, it would be
                    // read as well as the text.
                    Text(
                        text = sorts[selected],
                        modifier =
                            Modifier.padding(horizontal = 6.dp).semantics {
                                contentDescription = label
                            },
                    )
                    Icon(
                        painterResource(R.drawable.ic_arrow_drop_down),
                        contentDescription = null,
                        Modifier.size(18.dp),
                    )
                }
                Menu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    sections =
                        listOf(
                            sorts.mapIndexed { index, sort ->
                                MenuEntry(sort, selected = index == selected) {
                                    open = false
                                    onSort(index)
                                }
                            },
                        ),
                )
            }
            // The start padding lines it up with the button's icon when it goes under the button.
            if (count != null) {
                Text(
                    text = count,
                    style = MaterialTheme.typography.bodyMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        trailing()
    }
}

/**
 * A row with a label, an optional [description] and a switch at the end, such as Pure black. The
 * whole row toggles the switch and reads as one switch for TalkBack. A row not [enabled] shows its
 * switch as it is and cannot be changed, as Sources' radio-browser, which is always on; TalkBack
 * reads it as unavailable. [icon], when given, leads it in a tonal circle, as a settings item's.
 */
@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    ToggleRow(label, checked, onCheckedChange, Role.Switch, modifier, description, enabled, icon) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * A [SwitchRow] with a checkbox at its end in place of the switch, for one of several things to
 * tick, such as what a backup holds: the whole row ticks it, and TalkBack reads it as one checkbox,
 * its label, its [description] and whether it is ticked. A row not [enabled] cannot be changed, and
 * TalkBack reads it as unavailable.
 */
@Composable
fun CheckboxRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String?,
    enabled: Boolean,
    @DrawableRes icon: Int?,
) {
    ToggleRow(
        label,
        checked,
        onCheckedChange,
        Role.Checkbox,
        modifier,
        description,
        enabled,
        icon,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * The one layout of [SwitchRow] and [CheckboxRow]: [icon] in a tonal circle when given, [label] and
 * [description], then [control] at the end; the whole row toggles it, read as one control of
 * [role].
 */
@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    role: Role,
    modifier: Modifier,
    description: String?,
    enabled: Boolean,
    @DrawableRes icon: Int?,
    control: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = role,
                    onValueChange = onCheckedChange,
                )
                .heightIn(min = 64.dp)
                .padding(horizontal = Dimens.pageMargin, vertical = 8.dp),
    ) {
        if (icon != null) {
            TonalIcon(icon)
            Spacer(Modifier.width(Dimens.rowGap))
        }
        Column(Modifier.weight(1f).padding(end = Dimens.pageMargin)) {
            Headline(label, maxLines = Int.MAX_VALUE)
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        control()
    }
}

/**
 * Buttons for one choice among a few, such as the Mode's System, Light and Dark: Material's
 * connected button group, equal buttons 2 dp apart, the outer corners of the first and the last
 * fully round and the inner corners small, each keeping its shape whether pressed or not. The
 * chosen one is filled in the accent colour, the others tonal, and takes Material's checked shape
 * for the group, fully round, so that the choice is not shown by colour alone; the shape changes
 * within the button's bounds, so nothing moves, and the labels need no room for a tick, which would
 * stop three short labels sharing a narrow phone's width. TalkBack reads them as radio buttons with
 * the selected one marked. When a label would have to break a word to fit its share of the width,
 * as at large text sizes, the buttons stack instead, one per line, 2 dp apart, the first with its
 * top corners round and the last its bottom ones, as Material's vertical group.
 */
@Composable
fun ChoiceButtonGroup(
    choices: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gap = ButtonGroupDefaults.ConnectedSpaceBetween
    val leading = ButtonGroupDefaults.connectedLeadingButtonShape
    val trailing = ButtonGroupDefaults.connectedTrailingButtonShape
    val middle = ButtonGroupDefaults.connectedMiddleButtonShapes().shape as CornerBasedShape
    val round = CornerSize(percent = 50)
    val top = middle.copy(topStart = round, topEnd = round)
    val bottom = middle.copy(bottomStart = round, bottomEnd = round)
    fun shape(index: Int, across: Boolean): Shape =
        when (index) {
            0 -> if (across) leading else top
            choices.lastIndex -> if (across) trailing else bottom
            else -> middle
        }
    SideBySideOrElse(
        count = choices.size,
        item = { ChoiceButton(false, middle, onClick = {}) { ChoiceLabel(choices[it]) } },
        gap = gap,
        modifier = modifier,
        sideBySide = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier.fillMaxWidth().selectableGroup(),
            ) {
                choices.forEachIndexed { index, choice ->
                    ChoiceButton(
                        index == selected,
                        shape(index, across = true),
                        onClick = { onSelect(index) },
                        modifier = Modifier.weight(1f),
                        checkedShape = ButtonGroupDefaults.connectedButtonCheckedShape,
                    ) {
                        ChoiceLabel(choice)
                    }
                }
            }
        },
        otherwise = {
            Column(
                verticalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier.fillMaxWidth().selectableGroup(),
            ) {
                choices.forEachIndexed { index, choice ->
                    ChoiceButton(
                        index == selected,
                        shape(index, across = false),
                        onClick = { onSelect(index) },
                        // As tall as its touch target, which would otherwise reach past a button
                        // shorter than it into the gap, so that the gaps show 2 dp in a column too.
                        modifier =
                            Modifier.fillMaxWidth()
                                .heightIn(min = LocalMinimumInteractiveComponentSize.current),
                        checkedShape = ButtonGroupDefaults.connectedButtonCheckedShape,
                    ) {
                        ChoiceLabel(choice)
                    }
                }
            }
        },
    )
}

/** A [ChoiceButtonGroup]'s button's [label], centred. */
@Composable
private fun ChoiceLabel(label: String) {
    Text(label, textAlign = TextAlign.Center)
}

/**
 * Tiles for one choice among several, such as the sleep timer's lengths: rounded tiles three to a
 * row, 8 dp apart, at least [TILE_HEIGHT] tall, each as tall as the tallest in its row. They are a
 * [ChoiceButtonGroup]'s buttons in another shape: the chosen one filled in the accent colour, with
 * a tick before its label, the two centred together, the others tonal with their labels centred,
 * changing in place. Every tile is as tall as its label beside the tick, laid out and not drawn, so
 * that no tile changes size when one is chosen.
 *
 * Each of [forms] holds every tile's label in one form, widest first, such as "1 hour", "1 hr" and
 * "1h": all the tiles show the widest form whose every label keeps to one line beside the tick, as
 * measured at the tiles' width and the text size, or else the last, which may then break between
 * its words. A tile shows its label with its figures larger than its words, "45m" with "45" large,
 * and screen readers read its description in place of the label ("45 minutes"), as radio buttons in
 * one group, the [selected] one marked; none is selected while [selected] is null. When a label of
 * the last form would have to break a word to fit a third of the width, as at large text sizes, the
 * tiles stack instead, one per row.
 */
@Composable
fun ChoiceTiles(
    forms: List<List<String>>,
    descriptions: List<String>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.large
    val gap = 8.dp
    val style = tileStyle()
    val figures = MaterialTheme.typography.titleLarge.toSpanStyle()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val tile =
        @Composable { label: String, index: Int, tileModifier: Modifier ->
            ChoiceButton(
                index == selected,
                shape,
                onClick = { onSelect(index) },
                modifier = tileModifier.heightIn(min = TILE_HEIGHT),
                contentPadding = PaddingValues(horizontal = TILE_SIDE, vertical = 8.dp),
                ticked = true,
            ) {
                TileLabel(label, descriptions[index], figures, style)
            }
        }
    BoxWithConstraints(modifier) {
        /**
         * The widest form whose every label keeps to one line beside the tick in tiles [width]
         * wide, or else the last. A pixel is left for the rounding of the tiles' shares of a row.
         */
        fun labelsFor(width: Dp): List<String> {
            val room =
                with(density) {
                    (width -
                            TILE_SIDE * 2 -
                            ToggleButtonDefaults.IconSize -
                            ToggleButtonDefaults.IconSpacing)
                        .toPx() - 1
                }
            return forms.firstOrNull { form ->
                form.all { measurer.measure(tileText(it, figures), style).size.width <= room }
            } ?: forms.last()
        }
        val across = (maxWidth - gap * (TILES_PER_ROW - 1)) / TILES_PER_ROW
        val acrossLabels = remember(forms, across, style, density) { labelsFor(across) }
        val stackedLabels = remember(forms, maxWidth, style, density) { labelsFor(maxWidth) }
        SideBySideOrElse(
            count = TILES_PER_ROW,
            // Each probe holds a column's tiles in the last form, so the widest word of each column
            // is measured.
            item = { column ->
                Box {
                    (column..descriptions.lastIndex step TILES_PER_ROW).forEach {
                        tile(forms.last()[it], it, Modifier)
                    }
                }
            },
            gap = gap,
            modifier = Modifier,
            sideBySide = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                ) {
                    descriptions.indices.chunked(TILES_PER_ROW).forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        ) {
                            row.forEach {
                                tile(acrossLabels[it], it, Modifier.weight(1f).fillMaxHeight())
                            }
                            repeat(TILES_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            },
            otherwise = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                ) {
                    descriptions.indices.forEach {
                        tile(stackedLabels[it], it, Modifier.fillMaxWidth())
                    }
                }
            },
        )
    }
}

/** The least height of a [ChoiceTiles] tile. */
private val TILE_HEIGHT = 56.dp

/** The room at each side of a [ChoiceTiles] tile's label. */
private val TILE_SIDE = 4.dp

private const val TILES_PER_ROW = 3

/** A [ChoiceTiles] tile's text style: the buttons', on lines as tall as the figures'. */
@Composable
private fun tileStyle(): TextStyle =
    MaterialTheme.typography.labelLarge.copy(
        lineHeight = MaterialTheme.typography.titleLarge.lineHeight,
    )

/** A [ChoiceTiles] tile's [label] with its figures in [figures]' style. */
private fun tileText(label: String, figures: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(label)
    FIGURES.findAll(label).forEach { addStyle(figures, it.range.first, it.range.last + 1) }
}

/**
 * A [ChoiceTiles] tile's [label], centred, in [style] with its figures in [figures]' style, as
 * `titleLarge`. The [description] is on the text, read in place of it: on the button, it would be
 * read as well as the text.
 */
@Composable
private fun TileLabel(label: String, description: String, figures: SpanStyle, style: TextStyle) {
    Text(
        tileText(label, figures),
        style = style,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { contentDescription = description },
    )
}

/** A run of digits, in any script. */
private val FIGURES = Regex("\\p{Nd}+")

/**
 * One button of a [ChoiceButtonGroup] or a [ChoiceTiles] tile, showing [content], in [shape], or
 * [checkedShape] while [checked], pressed or not, read as a radio button. With [ticked], a tick
 * shows before the content while [checked], so that the choice is not shown by colour alone, the
 * two centred together, as in Material's filter chip, and the content centred alone otherwise. The
 * content is given the width less the tick's room while ticked, and the whole width otherwise; the
 * button keeps the room of the content beside the tick, laid out and not drawn, so that it is as
 * large whether or not the tick shows. Its colours go from tonal to the accent colour and back at
 * the fast effects spring, as a control's look cross-fades (docs/design-system.md, motion); each is
 * drawn from the scheme on every frame, so that a new theme or mode reaches it at once, with the
 * rest of the window. The tick comes and goes at once, as an icon's look changes.
 */
@Composable
private fun ChoiceButton(
    checked: Boolean,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    checkedShape: Shape = shape,
    contentPadding: PaddingValues =
        ToggleButtonDefaults.contentPaddingFor(ToggleButtonDefaults.size),
    ticked: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val chosen by animateFloatAsState(if (checked) 1f else 0f, Motion.fastEffects())
    val container = lerp(scheme.secondaryContainer, scheme.primary, chosen)
    val colour = lerp(scheme.onSecondaryContainer, scheme.onPrimary, chosen)
    ToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        shapes =
            ToggleButtonShapes(
                shape = shape,
                pressedShape = if (checked) checkedShape else shape,
                checkedShape = checkedShape,
            ),
        colors =
            ToggleButtonDefaults.colors(
                containerColor = container,
                contentColor = colour,
                checkedContainerColor = container,
                checkedContentColor = colour,
            ),
        contentPadding = contentPadding,
        // Applied after the button's own checkbox role, so it replaces it.
        modifier =
            modifier.semantics {
                role = Role.RadioButton
                selected = checked
            },
    ) {
        if (ticked) {
            val tickRoom = Modifier.size(ToggleButtonDefaults.IconSize)
            val gap = Modifier.width(ToggleButtonDefaults.IconSpacing)
            KeptRoom(
                room = {
                    Row {
                        Spacer(tickRoom)
                        Spacer(gap)
                        content()
                    }
                },
                alignment = Alignment.Center,
            ) {
                if (checked) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tickRoom,
                        )
                        Spacer(gap)
                        content()
                    }
                } else {
                    content()
                }
            }
        } else {
            content()
        }
    }
}
