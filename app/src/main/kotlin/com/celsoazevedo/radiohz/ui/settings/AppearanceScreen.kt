package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.data.wallpaperAvailable
import com.celsoazevedo.radiohz.ui.components.ChoiceButtonGroup
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.components.scrollingPage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.DISABLED_ALPHA
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme

/**
 * Settings › Appearance (docs/features/settings-and-menu.md, appearance): the mode, with Pure black
 * in its group under it; then, in a group of their own, the Wallpaper colours switch on Android 12
 * and later, and the colour themes as swatches, which cannot be chosen while it is on. Each choice
 * applies at once.
 */
@Composable
fun AppearanceScreen(model: AppearanceViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    SubPage(
        Destination.Appearance,
        stringResource(R.string.settings_appearance),
        navigator::back,
    ) { padding ->
        val appearance = state.appearance ?: return@SubPage
        Column(
            Modifier.scrollingPage(padding),
        ) {
            Group(heading = stringResource(R.string.appearance_mode)) {
                item {
                    ChoiceButtonGroup(
                        choices = Mode.entries.map { stringResource(it.label) },
                        selected = appearance.mode.ordinal,
                        onSelect = { model.setMode(Mode.entries[it]) },
                        modifier =
                            Modifier.padding(horizontal = Dimens.pageMargin, vertical = 14.dp),
                    )
                }
                item {
                    SwitchRow(
                        label = stringResource(R.string.appearance_pure_black),
                        description = stringResource(R.string.appearance_pure_black_detail),
                        checked = appearance.pureBlack,
                        onCheckedChange = model::setPureBlack,
                    )
                }
            }
            Group(heading = stringResource(R.string.appearance_colour)) {
                if (wallpaperAvailable()) {
                    item {
                        SwitchRow(
                            label = stringResource(R.string.appearance_wallpaper_colours),
                            description =
                                stringResource(R.string.appearance_wallpaper_colours_detail),
                            checked = appearance.wallpaperColours,
                            onCheckedChange = model::setWallpaperColours,
                        )
                    }
                }
                item {
                    Swatches(
                        appearance.theme,
                        enabled = !appearance.wallpaperColours,
                        onSelect = model::setTheme,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

/**
 * A swatch for each theme, three to a row, or fewer when the window is narrow or their names need
 * the room, as at large text sizes. The chosen one has a ring and a tick. Not [enabled], as while
 * the wallpaper colours are on, they are dimmed and cannot be chosen, and still show the theme kept
 * for when they go off.
 */
@Composable
private fun Swatches(
    selected: Theme,
    enabled: Boolean,
    onSelect: (Theme) -> Unit,
    modifier: Modifier = Modifier,
) {
    val schemes = remember {
        // The light colours at standard contrast, in every mode, as the design shows them.
        Theme.entries.associateWith {
            themeColorScheme(it, ContrastLevel.Standard, SchemeStyle.Light)
        }
    }
    FlowRow(
        maxItemsInEachRow = 3,
        horizontalArrangement = Arrangement.SpaceAround,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .selectableGroup()
                .alpha(if (enabled) 1f else DISABLED_ALPHA)
                .padding(horizontal = Dimens.pageMargin - 4.dp, vertical = 4.dp),
    ) {
        Theme.entries.forEach { theme ->
            Swatch(
                name = stringResource(theme.label),
                colours = schemes.getValue(theme),
                selected = theme == selected,
                enabled = enabled,
                onClick = { onSelect(theme) },
            )
        }
    }
}

/**
 * One theme: a circle of its colours, the primary colour over its secondary and tertiary
 * containers, with [name] under it. TalkBack reads the name and whether it is selected, and
 * unavailable when not [enabled]: the name is the swatch's own label, and its text gives services
 * nothing, so that a swatch whose name a scrolling edge hides still says it, as a favourite's tile
 * does. The chosen one shows a ring and a tick, so the choice does not rest on colour, and the
 * others a thin edge. When the choice changes, the marks cross-fade; the name's colour changes at
 * once, with the app's colours.
 */
@Composable
private fun Swatch(
    name: String,
    colours: ColorScheme,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val marks = SwatchMarks(MaterialTheme.colorScheme)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier.widthIn(min = 76.dp)
                .clip(MaterialTheme.shapes.medium)
                .selectable(
                    selected = selected,
                    interactionSource = null,
                    // The focus ring in its own shape, not in that of the group's item it is in.
                    indication = ripple(focusRingShape = MaterialTheme.shapes.medium),
                    enabled = enabled,
                    role = Role.RadioButton,
                    onClick = onClick,
                )
                .semantics { contentDescription = name }
                .padding(4.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(SwatchSize)) {
            Canvas(Modifier.size(SwatchSize)) {
                val circle =
                    Size(size.width - RingWidth.toPx() * 2, size.height - RingWidth.toPx() * 2)
                val corner = Offset(RingWidth.toPx(), RingWidth.toPx())
                // Clockwise from the right: the bottom right, the bottom left, then the top half.
                // The same right to left: the parts show colours, not a direction.
                drawArc(colours.secondaryContainer, 0f, 90f, true, corner, circle)
                drawArc(colours.tertiaryContainer, 90f, 90f, true, corner, circle)
                drawArc(colours.primary, 180f, 180f, true, corner, circle)
            }
            // The ring and the tick, or the edge, replace one another by a cross-fade, as a
            // control's look does.
            CrossfadeContent(selected) { chosen ->
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(SwatchSize)) {
                    Canvas(Modifier.size(SwatchSize)) {
                        if (chosen) {
                            val stroke = RingStroke.toPx()
                            drawCircle(
                                marks.chosen,
                                radius = size.minDimension / 2 - stroke / 2,
                                style = Stroke(width = stroke),
                            )
                        } else {
                            drawCircle(
                                marks.edge,
                                radius = size.minDimension / 2 - RingWidth.toPx(),
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }
                    }
                    if (chosen) {
                        Surface(
                            shape = CircleShape,
                            color = marks.gap,
                            modifier = Modifier.size(20.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                tint = marks.chosen,
                                modifier = Modifier.padding(2.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) marks.chosen else marks.name,
            textAlign = TextAlign.Center,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * The colours of the swatches' marks, from the page's [scheme]: the chosen one's ring, tick and
 * name ([chosen]), on the swatches' group and on the disc behind the tick ([gap], the group's
 * colour); the edge of the others ([edge]), which shows where a pale circle ends on the group, so
 * it takes the outline colour, 3:1 on the group, not the fainter outline variant; and their names
 * ([name]).
 */
internal class SwatchMarks(scheme: ColorScheme) {
    val chosen = scheme.onSurface
    val gap = scheme.surfaceContainer
    val edge = scheme.outline
    val name = scheme.onSurfaceVariant
}

/** A swatch with room for the ring around the chosen one. */
private val SwatchSize = 66.dp

/** The space around the circle: the gap and the ring of the chosen one. */
private val RingWidth = 5.dp

/** The width of the chosen one's ring. */
private val RingStroke = 2.dp

/** Each theme's name. */
@get:StringRes
internal val Theme.label: Int
    get() =
        when (this) {
            Theme.Orange -> R.string.theme_orange
            Theme.Yellow -> R.string.theme_yellow
            Theme.Lime -> R.string.theme_lime
            Theme.Green -> R.string.theme_green
            Theme.Teal -> R.string.theme_teal
            Theme.Blue -> R.string.theme_blue
            Theme.Purple -> R.string.theme_purple
            Theme.Pink -> R.string.theme_pink
            Theme.Graphite -> R.string.theme_graphite
        }

/** Each mode's name. */
@get:StringRes
internal val Mode.label: Int
    get() =
        when (this) {
            Mode.System -> R.string.mode_system
            Mode.Light -> R.string.mode_light
            Mode.Dark -> R.string.mode_dark
        }
