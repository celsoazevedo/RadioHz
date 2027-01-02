package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.format.bitrateLabel
import com.celsoazevedo.radiohz.ui.format.formatLabel
import com.celsoazevedo.radiohz.ui.format.placeAndTags
import com.celsoazevedo.radiohz.ui.format.sourceLabel
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.KeptRoom
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import com.celsoazevedo.radiohz.ui.theme.rememberRingShape
import com.celsoazevedo.radiohz.ui.theme.startEdge
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A row in a list of things other than stations to browse: a listening session, a song, a
 * recording, a setting. [headline] is its first line and [supporting] its second; [accent] shows
 * the second line in the accent colour, for the session in progress; [selected] highlights the row
 * as the one chosen, and with [outlined] that highlight has a 2 dp outline in the accent colour
 * (`primary`), in its shape, over its fill: the session whose songs show beside the list, told
 * apart from the session in progress, whose highlight is near its own in some themes; while the
 * list is selecting, the tick's highlight takes the place of both. [leading] is usually a
 * [StationLogo] at [Dimens.listRowLogo], or a time; [trailing] usually one icon button, labelled
 * with the row's item ("Play FIP", "Copy Low Tide"), since a list shows many. With [onClick] the
 * row reads as one item for TalkBack and responds as [itemClickable] does; [onClickLabel] says what
 * a tap does ("Show songs"), as [onLongClickLabel] does for press and hold. Both lines show whole,
 * as a setting's value or a choice's detail must; with [summary], for a row that sums up an item of
 * a list to browse (a session, a song, a recording, a station of one's own), each takes at most two
 * lines of text, ending in an ellipsis when longer, and screen readers get the full text
 * (docs/design-system.md, text length). With [supportingChanges] the second line is a value that
 * changes while the row is shown (a setting's): a new value fades through in place, its room
 * following smoothly when it takes more lines or fewer, and the line opens its room as it comes and
 * closes it as it goes (docs/design-system.md, motion); a new value with the same [supportingKey],
 * as a share done that goes up, replaces the last in place at once. [below] is drawn under the
 * second line, in its room, with it, or under the first when there is no second. With [ticked], not
 * null while its list's items are being selected, the row shows a [SelectionTick] in place of
 * [trailing], each cross-fading into the other, is highlighted while ticked, and tells screen
 * readers whether it is selected. In a [GroupItem], a highlight fills the item, and the [accent]
 * row, the session in progress, is highlighted in the playing colour (docs/design-system.md, the
 * grouped list). With [headlineLocale] the first line is marked as text in that language, for its
 * letters and for screen readers, which read it in that language's voice: a language named in
 * itself.
 *
 * [beside] is the first line of the row beside this one in a list of two columns ([besideIndex]) of
 * rows of one line each, as Stations' Genres and Countries: the row keeps the room of that line
 * too, its own centred in it, so that the two rows of a line are as tall as each other
 * (docs/design-system.md, the grouped list).
 */
@Composable
fun ListRow(
    headline: String,
    modifier: Modifier = Modifier,
    headlineLocale: Locale? = null,
    supporting: String? = null,
    accent: Boolean = false,
    selected: Boolean = false,
    outlined: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    summary: Boolean = false,
    supportingChanges: Boolean = false,
    ticked: Boolean? = null,
    supportingKey: Any? = supporting,
    below: (@Composable () -> Unit)? = null,
    beside: String? = null,
) {
    val highlighted = if (ticked != null) ticked else selected
    val playingHighlight = accent && !highlighted && LocalInGroup.current
    val textColour =
        when {
            highlighted -> MaterialTheme.colorScheme.onSecondaryContainer
            playingHighlight -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> Color.Unspecified
        }
    val outline = outlined && selected && ticked == null
    RowFrame(
        modifier =
            modifier
                .then(selectedRow(highlighted, ticked))
                .then(playingRow(playingHighlight))
                .then(outlinedRow(outline)),
        minHeight = 56.dp,
        onClick = onClick,
        onClickLabel = onClickLabel,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        leading = leading,
        trailing =
            if (trailing == null && ticked == null) null
            else ({ TrailingOrTick(ticked, textColour, trailing) }),
        steadyLines = supportingChanges,
        ringShape = if (outlined) ringWithin(outline) else null,
    ) {
        val lines = if (summary) ROW_LINES else Int.MAX_VALUE
        val first: @Composable () -> Unit = {
            Headline(headline, colour = textColour, maxLines = lines, locale = headlineLocale)
        }
        if (beside == null) first()
        else
            KeptRoom(
                { Headline(beside, maxLines = lines) },
                alignment = Alignment.CenterStart,
                content = first,
            )
        if (supportingChanges) {
            // The line opens its room as it comes and closes it as it goes, showing the last
            // value it had, and keeping to the headline above it as the lines move to their
            // centre; a value replaces another in place.
            val line =
                rememberLastNonNull(supporting?.let { SupportingLine(it, supportingKey, below) })
            AnimatedVisibility(
                supporting != null,
                enter = Motion.expandUnder,
                exit = Motion.collapseUnder,
            ) {
                // As wide as the lines, so that only its height follows a new value: a width
                // that followed would cut the value from its end as it fades. The text keeps its
                // own width in it: one as wide as the lines loses a pixel at their edge while a
                // page grows as it comes.
                FadeThroughContent(
                    line ?: SupportingLine("", null, null),
                    Modifier.fillMaxWidth(),
                    contentKey = { it.key },
                    resize = true,
                ) {
                    Column {
                        Box { Supporting(it.text, accent, textColour, maxLines = lines) }
                        it.below?.invoke()
                    }
                }
            }
        } else {
            if (supporting != null) Supporting(supporting, accent, textColour, maxLines = lines)
            below?.invoke()
        }
    }
}

/**
 * A row's second line: its [text], the [key] of what it is the value of, and what is [below] it.
 */
private class SupportingLine(
    val text: String,
    val key: Any?,
    val below: (@Composable () -> Unit)?,
)

/**
 * A row's highlight while [highlighted], the selected row's colour, and its selected state for
 * screen readers: while [ticked] is not null, whether it is ticked, read as selected or not
 * selected; otherwise selected while highlighted, as the session shown beside the list.
 */
@Composable
private fun selectedRow(highlighted: Boolean, ticked: Boolean?): Modifier {
    val highlight =
        when {
            !highlighted -> Modifier
            // The group item's own shape holds it.
            LocalInGroup.current ->
                Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
            else ->
                Modifier.clip(SelectedShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
        }
    return when {
        ticked != null -> highlight.semantics { selected = ticked }
        highlighted -> highlight.semantics { selected = true }
        else -> highlight
    }
}

/**
 * The highlight of the playing station or the session in progress in a [GroupItem], while
 * [highlighted]: the item filled in the playing colour (`primaryContainer`), its text and icons in
 * that colour's own (`onPrimaryContainer`).
 */
@Composable
private fun playingRow(highlighted: Boolean): Modifier =
    if (highlighted) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier

/**
 * A row's outline while [outlined]: 2 dp in the accent colour (`primary`), in the shape its
 * highlight takes, the group item's own in a [GroupItem], drawn over the row.
 */
@Composable
private fun outlinedRow(outlined: Boolean): Modifier =
    if (outlined) {
        Modifier.border(
            2.dp,
            MaterialTheme.colorScheme.primary,
            if (LocalInGroup.current) LocalGroupItemShape.current else SelectedShape,
        )
    } else {
        Modifier
    }

/**
 * The shape of the focus ring of a row that may be [outlined]: the row's own, and while it is, a
 * little inside the outline, which would cover it.
 */
@Composable
private fun ringWithin(outlined: Boolean): Shape {
    val row = if (LocalInGroup.current) LocalGroupItemShape.current else LoneRowRing
    return rememberRingShape(if (outlined) RingShape(row, sides = 3.dp, ends = 3.dp) else row)
}

/**
 * A row's [trailing] control, or, while [ticked] is not null, a [SelectionTick] in its place, each
 * cross-fading into the other. The tick takes an icon button's 48 dp, as the controls at a row's
 * end do, so that the row keeps its width and its lines their lines. The tick, and what a control
 * draws in no colour of its own, as a three-dot button, are in [colour] when given (a highlighted
 * row's).
 */
@Composable
private fun TrailingOrTick(
    ticked: Boolean?,
    colour: Color,
    trailing: (@Composable () -> Unit)?,
) {
    CrossfadeContent(ticked, contentKey = { it != null }) {
        if (it != null) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                SelectionTick(it, tint = colour)
            }
        } else {
            CompositionLocalProvider(
                LocalContentColor provides colour.takeOrElse { LocalContentColor.current },
            ) {
                trailing?.invoke()
            }
        }
    }
}

/**
 * The tick of an item that can be selected, while its list's items are being selected: a filled
 * tick in a circle while [ticked], in the selected row's colour, and an empty circle otherwise, in
 * the secondary text colour; the one cross-fades into the other. [tint], when given, colours the
 * tick in both states, for a tick on a highlight, as the playing row's is while not ticked. A
 * picture only: the item tells screen readers whether it is selected.
 */
@Composable
fun SelectionTick(
    ticked: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    CrossfadeContent(ticked, modifier) {
        Icon(
            painterResource(
                if (it) R.drawable.ic_check_circle_filled else R.drawable.ic_radio_button_unchecked,
            ),
            contentDescription = null,
            tint =
                tint.takeOrElse {
                    if (it) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                },
        )
    }
}

/**
 * The selected row's highlight: rounded, and inset from the row's sides by drawing, not by padding,
 * so that the row's content stays where it is as the row is chosen and left (docs/design-system.md,
 * motion).
 */
private val SelectedShape =
    object : Shape {
        override fun createOutline(
            size: Size,
            layoutDirection: LayoutDirection,
            density: Density,
        ): Outline {
            val inset = with(density) { 8.dp.toPx() }
            val radius = with(density) { 16.dp.toPx() }
            return Outline.Rounded(
                RoundRect(inset, 0f, size.width - inset, size.height, CornerRadius(radius)),
            )
        }
    }

/** The focus ring of a row in no group: the shape of its highlight ([SelectedShape]). */
private val LoneRowRing = RingShape(corner = 16.dp, sides = 8.dp)

/**
 * A station in a list (docs/features/stations.md, station row): its logo, its name, the place and
 * tags line, which a saved station starts with the label of where it came from ("Your station",
 * "Icecast") only with [showSource], which the search results set, the format and bitrate labels
 * when [showLabels] is set (Favourites hides them), and the heart, which is hidden while
 * [isFavourite] is not known (null). While [playing], the second line reads "Playing now" in the
 * accent colour, with the playing icon. A tap calls [onClick], which plays the station, so screen
 * readers say a tap plays ("Play", or [onClickLabel] when given); with [onClick] null a tap does
 * nothing, as in Favourites' reorder mode. [onLongClick], when given, is press and hold and
 * right-click. The row reads as one item; the heart is its own button, labelled with the station.
 * The name and the second line take at most two lines each, ending in an ellipsis when longer;
 * screen readers get the full text.
 *
 * Nothing in the row moves as what it shows changes (docs/design-system.md, motion): it keeps the
 * room of every line, its lines centred in it, so that a row without a second line or labels is as
 * tall as its [StationRowPlaceholder] and as a row that has them; it keeps the heart's room while
 * the heart is hidden, and the heart comes into it by a cross-fade; and "Playing now" and the
 * second line fade through in place, a line of another height changing the room smoothly.
 *
 * With [ticked], not null while its list's stations are being selected, the row shows a
 * [SelectionTick] in the heart's room instead of the heart, is highlighted while ticked, and tells
 * screen readers whether it is selected, as [ListRow] does. In a [GroupItem] the playing station is
 * highlighted in the playing colour, which fills the item, as a ticked row's highlight does.
 *
 * With [chosen], not null in a list that one station is chosen from, the row is a choice, as
 * [ChoiceRow] is: a radio button comes before the logo, a tap chooses it, screen readers read a
 * radio button, chosen or not, and there is no heart nor its room.
 *
 * [beside] is the station of the row beside this one in a list of two columns ([besideIndex]), as
 * on the Stations page: the row keeps the room of that row's lines too, so that the two rows of a
 * line are as tall as each other, the taller one's lines setting the height of both and the shorter
 * one's centred in it, and neither column has a gap under a row shorter than its neighbour. Its
 * second line keeps the room of both the place and tags and "Playing now", so that the row is as
 * tall as its neighbour keeps room for, playing or not, and nothing in the line moves as it starts
 * or stops playing. With [tallest], as Favourites' rows in two columns, the row keeps the room of
 * the tallest it can be, a name and a second line of two lines each, so that every row of the list
 * is as tall, whatever it or its neighbour shows, and keeps its height as the favourites move
 * (docs/design-system.md, the grouped list).
 */
@Composable
fun StationRow(
    station: Station,
    isFavourite: Boolean?,
    onClick: (() -> Unit)?,
    onFavouriteClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    playing: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClickLabel: String? = null,
    ticked: Boolean? = null,
    showSource: Boolean = false,
    beside: Station? = null,
    tallest: Boolean = false,
    chosen: Boolean? = null,
) {
    val text = rememberRowText(station, showSource)
    // A highlighted row's text and icons take the highlight's own colour.
    val playingHighlight = playing && ticked != true && LocalInGroup.current
    val textColour =
        when {
            ticked == true -> MaterialTheme.colorScheme.onSecondaryContainer
            playingHighlight -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> Color.Unspecified
        }
    RowFrame(
        modifier =
            modifier
                .then(selectedRow(ticked == true, ticked))
                .then(playingRow(playingHighlight))
                .then(if (chosen != null) Modifier.radioButton(chosen) else Modifier),
        minHeight = StationRowMinHeight,
        onClick = onClick,
        onClickLabel = onClickLabel ?: if (chosen == null) stringResource(R.string.play) else null,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        leading = {
            RadioAndLogo(chosen) { StationLogo(station, Modifier.size(Dimens.stationRowLogo)) }
        },
        trailing =
            if (chosen != null) null
            else
                ({
                    TrailingOrTick(ticked, textColour) {
                        CrossfadeContent(
                            isFavourite,
                            contentKey = { it != null },
                            room = { FavouriteButton(false, {}, stationName = station.name) },
                        ) {
                            if (it != null) {
                                FavouriteButton(
                                    it,
                                    onFavouriteClick,
                                    stationName = station.name,
                                    tint = textColour,
                                )
                            }
                        }
                    }
                }),
    ) {
        // The row's lines, centred in the room of all of them, which the row keeps whatever it
        // shows.
        KeptRoom(
            room = {
                LinesRoom(labels = showLabels, lines = if (tallest) ROW_LINES else 1)
                if (beside != null) BesideRoom(beside, showLabels, showSource)
            },
            alignment = Alignment.CenterStart,
        ) {
            Column {
                Headline(station.name, colour = textColour)
                // As wide as the lines, so that only its height follows: a width that followed
                // would cut the line from its end as it fades. The line keeps its own width in it,
                // as in [ListRow].
                // In the tallest room, and beside another row, whose room is of this row's place
                // and tags, the line keeps the room of both, so that the lines, centred in it, do
                // not move as the station starts or stops playing.
                KeptRoom(
                    room = {
                        if (tallest || beside != null) {
                            SecondLine(text, playingNow = false, stationId = null, textColour)
                            PlayingNow(stationId = null)
                        }
                    },
                ) {
                    FadeThroughContent(playing, Modifier.fillMaxWidth(), resize = true) { playingNow
                        ->
                        Box { SecondLine(text, playingNow, station.id, textColour) }
                    }
                }
                if (showLabels) Labels(text.labels, textColour)
            }
        }
    }
}

/** A station row's [logo], after a radio button while [chosen] is not null. */
@Composable
private fun RadioAndLogo(chosen: Boolean?, logo: @Composable () -> Unit) {
    if (chosen == null) return logo()
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = chosen, onClick = null)
        Spacer(Modifier.width(Dimens.rowGap))
        logo()
    }
}

/**
 * What a station row writes besides the name: the place and tags [line], the label of where a saved
 * station came from, [source], when the row shows it, and the format and bitrate [labels].
 */
private class RowText(val line: String, val source: String?, val labels: List<String>)

/** The [RowText] of [station]'s row, which shows where it came from with [showSource]. */
@Composable
private fun rememberRowText(station: Station, showSource: Boolean): RowText {
    val locale = LocalConfiguration.current.locales[0]
    val resources = LocalResources.current
    return remember(station, locale, resources, showSource) {
        RowText(
            line = placeAndTags(station, locale),
            source = if (showSource) sourceLabel(resources, station) else null,
            labels =
                listOfNotNull(formatLabel(station.codec), bitrateLabel(resources, station.bitrate)),
        )
    }
}

/**
 * A station row's second line: "Playing now" with the playing icon of [stationId] while
 * [playingNow], or else the place and tags, after where a saved station came from when shown.
 */
@Composable
private fun SecondLine(text: RowText, playingNow: Boolean, stationId: String?, colour: Color) {
    when {
        playingNow -> PlayingNow(stationId, colour = colour)
        text.source != null -> SourceAndLine(text.source, text.line, colour)
        text.line.isNotEmpty() -> Supporting(text.line, accent = false, colour)
    }
}

/**
 * A station row's format and bitrate [labels], under its second line, when it has any, in [colour]
 * when given (a highlighted row's).
 */
@Composable
private fun Labels(labels: List<String>, colour: Color = Color.Unspecified) {
    if (labels.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(top = LabelsGap),
    ) {
        labels.forEach { QualityLabel(it, colour = colour) }
    }
}

/**
 * The room of the lines of the row beside a station row in a list of two columns: [station]'s name,
 * its second line and its labels with [showLabels], laid out as its own row lays them out, at the
 * same width, so that the room is as tall as its lines. It is the room of the place and tags even
 * while that station plays: its own row keeps that room then too ([StationRow]).
 */
@Composable
private fun BesideRoom(station: Station, showLabels: Boolean, showSource: Boolean) {
    val text = rememberRowText(station, showSource)
    Column {
        Headline(station.name)
        SecondLine(text, playingNow = false, stationId = null, Color.Unspecified)
        if (showLabels) Labels(text.labels)
    }
}

/**
 * The index of the station row beside the one at [index] in a list of [count] in [columns] columns,
 * filled row by row, or null when no row is beside it. Station lists have one column or two
 * ([WindowLayout.stationColumns]).
 */
fun besideIndex(index: Int, count: Int, columns: Int): Int? =
    if (columns < 2) null else (index xor 1).takeIf { it < count }

/**
 * A saved station's second line: the label of where it came from, [source], then its place and
 * tags, [line], when it has them, the two on one baseline.
 */
@Composable
private fun SourceAndLine(source: String, line: String, colour: Color = Color.Unspecified) {
    Row {
        QualityLabel(source, Modifier.alignByBaseline(), colour)
        if (line.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Supporting(line, accent = false, colour, modifier = Modifier.alignByBaseline())
        }
    }
}

/**
 * Holds the place of a [StationRow] not loaded yet, as in a paged list: as tall as a row with a
 * one-line name, a one-line second line and its labels, at the current text size, so the list does
 * not move when the row loads. It is empty for screen readers, which pass over it, and takes no
 * focus. With [beside], the station of the row beside it in a list of two columns, it keeps the
 * room of that row's lines too, as [StationRow] does, laid out at a row's width, its logo's and its
 * heart's rooms kept, so that it is as tall as that row; [showSource] as that row has it. With
 * [choice] it is the place of a row that is a choice, with a radio button and no heart.
 */
@Composable
fun StationRowPlaceholder(
    modifier: Modifier = Modifier,
    beside: Station? = null,
    showSource: Boolean = false,
    choice: Boolean = false,
) {
    RowFrame(
        modifier = modifier.clearAndSetSemantics {},
        minHeight = StationRowMinHeight,
        onClick = null,
        onClickLabel = null,
        onLongClick = null,
        onLongClickLabel = null,
        leading = {
            RadioAndLogo(if (choice) false else null) {
                Spacer(Modifier.size(Dimens.stationRowLogo))
            }
        },
        trailing = if (choice) null else ({ KeptRoom(room = { FavouriteButton(false, {}) }) {} }),
    ) {
        KeptRoom(
            room = {
                LinesRoom(labels = true)
                if (beside != null) BesideRoom(beside, showLabels = true, showSource)
            },
        ) {}
    }
}

/**
 * The room of a station row's lines when it has them all: a name of [lines] lines, a second line of
 * [lines] lines, as tall as the taller of the place and tags and "Playing now", and, with [labels],
 * the labels. Each is the row's own line laid out, at every density and text size. A row and its
 * placeholder keep it with one line each as the room of their lines, so that a row is as tall as
 * its placeholder, and as a row that has every line, whatever it shows (docs/design-system.md,
 * motion); a row that keeps the tallest room keeps it with two, the most each line takes.
 */
@Composable
private fun LinesRoom(labels: Boolean, lines: Int = 1) {
    Column {
        Headline("", minLines = lines)
        Box {
            Supporting("", accent = false, minLines = lines)
            PlayingNow(stationId = null, text = "")
        }
        if (labels) Box(Modifier.padding(top = LabelsGap)) { QualityLabel("") }
    }
}

/** The least height of a station row, its logo with room around it. */
private val StationRowMinHeight = 64.dp

/** The space between a station row's second line and its labels. */
private val LabelsGap = 2.dp

/**
 * The least width of a station row whose second line is [textSize], as the user's text size makes
 * it: wide enough for its name's words, its labels and "Playing now" to stay whole, of which
 * "Playing now", on one line, needs the most (StationColumnsTest checks every row at this width).
 * It is the width of one of two columns of station rows, each in its group's item: half the margins
 * at the page's sides and between the columns, the row's own, the logo and its gap, the playing
 * icon and its gap (18 and 4 dp), and the heart (48 dp) do not grow with the text; the text needs
 * [LEAST_TEXT_WIDTH] times its size.
 */
internal fun stationRowLeastWidth(textSize: Dp): Dp =
    Dimens.pageMargin * 3 / 2 +
        Dimens.pageMargin +
        Dimens.stationRowLogo +
        Dimens.rowGap +
        18.dp +
        4.dp +
        48.dp +
        Dimens.iconButtonEnd +
        textSize * LEAST_TEXT_WIDTH

/**
 * The least width of a row's text, in the size of its second line: room for "Riverside Classical"
 * and most names of two words on one line. "Playing now", the longest text that must stay on one
 * line, takes 5.4 to 5.6 in English at the text sizes Android offers.
 */
private const val LEAST_TEXT_WIDTH = 8f

/**
 * The layout every row shares: [leading], the text [content], then [trailing], each centred in the
 * row's height, which is at least [minHeight] and grows with its text. With [steadyLines], the
 * text, whose height changes while it shows (a setting's value coming or going), and what is beside
 * it, as a setting's icon, move to their new centre steadily, at the default spatial spring, rather
 * than follow the row's height: centred in a least height, it would stop moving all at once where
 * the text outgrows it, after a jump at the room's quick start (docs/design-system.md, motion). The
 * keyboard's focus shows as a ring in [ringShape], or else in the shape of the row's highlight, its
 * item's in a group.
 */
@Composable
private fun RowFrame(
    modifier: Modifier,
    minHeight: Dp,
    onClick: (() -> Unit)?,
    onClickLabel: String?,
    onLongClick: (() -> Unit)?,
    onLongClickLabel: String?,
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    steadyLines: Boolean = false,
    ringShape: Shape? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val clickable =
        when {
            onClick != null ->
                Modifier.itemClickable(
                    onClick = onClick,
                    onClickLabel = onClickLabel,
                    onLongClick = onLongClick,
                    onLongClickLabel = onLongClickLabel,
                    ringShape = ringShape ?: LoneRowRing.takeUnless { LocalInGroup.current },
                )
            onLongClick != null -> Modifier.itemLongClickable(onLongClick, onLongClickLabel)
            else -> Modifier.semantics(mergeDescendants = true) {}
        }
    val scope = rememberCoroutineScope()
    val linesPlace = remember { SteadyPlace() }
    val leadingPlace = remember { SteadyPlace() }
    val trailingPlace = remember { SteadyPlace() }
    Layout(
        content = {
            if (leading != null) Box(Modifier.layoutId(RowPart.Leading)) { leading() }
            Column(Modifier.layoutId(RowPart.Lines), content = content)
            if (trailing != null) Box(Modifier.layoutId(RowPart.Trailing)) { trailing() }
        },
        modifier =
            modifier
                .fillMaxWidth()
                .then(clickable)
                .heightIn(min = minHeight)
                .padding(
                    start = Dimens.pageMargin,
                    end = if (trailing == null) Dimens.pageMargin else Dimens.iconButtonEnd,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val first = measurables.firstOrNull { it.layoutId == RowPart.Leading }?.measure(loose)
        val gap = if (first == null) 0 else Dimens.rowGap.roundToPx()
        val beforeLines = (first?.width ?: 0) + gap
        val afterFirst = (constraints.maxWidth - beforeLines).coerceAtLeast(0)
        val last =
            measurables
                .firstOrNull { it.layoutId == RowPart.Trailing }
                ?.measure(loose.copy(maxWidth = afterFirst))
        val linesWidth = (afterFirst - (last?.width ?: 0)).coerceAtLeast(0)
        val lines =
            measurables
                .first { it.layoutId == RowPart.Lines }
                .measure(loose.copy(minWidth = linesWidth, maxWidth = linesWidth))
        val height =
            constraints.constrainHeight(maxOf(first?.height ?: 0, lines.height, last?.height ?: 0))
        val width = constraints.maxWidth
        layout(width, height) {
            fun centred(part: Int) = Alignment.CenterVertically.align(part, height)
            fun steady(top: Int, place: SteadyPlace) =
                if (steadyLines) place.at(top, scope) else top
            first?.placeRelative(0, steady(centred(first.height), leadingPlace))
            lines.placeRelative(beforeLines, steady(centred(lines.height), linesPlace))
            last?.placeRelative(width - last.width, steady(centred(last.height), trailingPlace))
        }
    }
}

/** The parts of a [RowFrame]. */
private enum class RowPart {
    Leading,
    Lines,
    Trailing,
}

/**
 * A place along one axis that moves to each new place it is given at the default spatial spring,
 * from where it is drawn; the first place it is given it takes at once. Read while placing, so that
 * each step of the move places again without composing.
 */
private class SteadyPlace {
    private var place: Animatable<Float, AnimationVector1D>? = null
    private var target = 0

    /** Where to place now, on the way to [target], moving there in [scope] when it is new. */
    fun at(target: Int, scope: CoroutineScope): Int {
        val current =
            place
                ?: Animatable(target.toFloat()).also {
                    place = it
                    this.target = target
                }
        if (target != this.target) {
            this.target = target
            // With Android's Remove animations setting, there at once, as every change is.
            if (scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
                scope.launch { current.snapTo(target.toFloat()) }
                return target
            }
            scope.launch { current.animateTo(target.toFloat(), Motion.spatial()) }
        }
        return current.value.roundToInt()
    }
}

/**
 * A row's first line, the one style of every row's: in [colour] when given (a selected row's), in
 * at most [maxLines] lines and at least [minLines], as a room of that many lines, marked as text in
 * [locale] when given. A row with a layout of its own, as a switch's or an alarm's choice, uses it
 * for its name.
 */
@Composable
internal fun Headline(
    text: String,
    modifier: Modifier = Modifier,
    colour: Color = Color.Unspecified,
    maxLines: Int = ROW_LINES,
    locale: Locale? = null,
    minLines: Int = 1,
) {
    Text(
        text = inLanguage(text, locale),
        modifier = modifier,
        style = MaterialTheme.typography.titleSmall,
        color = colour.takeOrElse { MaterialTheme.colorScheme.onSurface },
        textAlign = startEdge,
        maxLines = maxLines,
        minLines = minLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * A row's second line, in the accent colour when [accent], in [colour] when given, in at most
 * [maxLines] lines and at least [minLines], as a room of that many lines.
 */
@Composable
private fun Supporting(
    text: String,
    accent: Boolean,
    colour: Color = Color.Unspecified,
    maxLines: Int = ROW_LINES,
    modifier: Modifier = Modifier,
    minLines: Int = 1,
) {
    Text(
        text = text,
        modifier = modifier,
        minLines = minLines,
        style =
            if (accent) MaterialTheme.typography.bodyMediumEmphasized
            else MaterialTheme.typography.bodyMedium,
        color =
            colour.takeOrElse {
                if (accent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            },
        textAlign = startEdge,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The most lines of text each line of a row takes (docs/design-system.md, text length). */
private const val ROW_LINES = 2

/**
 * [text], as text in [locale] when given: Compose hands the locale to screen readers as Android's
 * LocaleSpan, so TalkBack reads "日本語" in a Japanese voice in an English list.
 */
internal fun inLanguage(text: String, locale: Locale?): AnnotatedString =
    if (locale == null) {
        AnnotatedString(text)
    } else {
        AnnotatedString(
            text,
            listOf(
                AnnotatedString.Range(
                    SpanStyle(localeList = LocaleList(locale.toLanguageTag())),
                    0,
                    text.length,
                ),
            ),
        )
    }

/**
 * "Playing now", with the playing icon of the station with [stationId], in the accent colour, or in
 * [colour] when given (a ticked row's). With [text] empty and no [stationId] it is the line's room
 * alone, with nothing in it to find, read or move.
 */
@Composable
private fun PlayingNow(
    stationId: String?,
    text: String = stringResource(R.string.playing_now),
    colour: Color = Color.Unspecified,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PlayingIcon(
            stationId = stationId,
            tint = colour.takeOrElse { MaterialTheme.colorScheme.primary },
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Supporting(text, accent = true, colour)
    }
}

/**
 * A small label, of a format, a bitrate or a saved station's source: text in a thin outline, both
 * in [colour] when given (a highlighted row's), else the text in the secondary text colour and the
 * outline in the outline variant.
 */
@Composable
private fun QualityLabel(
    text: String,
    modifier: Modifier = Modifier,
    colour: Color = Color.Unspecified,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = colour.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant },
        modifier =
            modifier
                .border(
                    1.dp,
                    colour.takeOrElse { MaterialTheme.colorScheme.outlineVariant },
                    QualityLabelShape,
                )
                .padding(horizontal = 5.dp),
    )
}

private val QualityLabelShape = RoundedCornerShape(5.dp)

/**
 * An item of Settings or one of its pages that opens a page or a window: its [name], its [value]
 * under it, and its [icon], if any, in a tonal circle; a tap calls [onClick], which TalkBack reads
 * as "Open". A value that [changes] while the row shows changes in place ([ListRow]'s
 * supportingChanges).
 */
@Composable
fun OptionRow(
    @StringRes name: Int,
    value: String?,
    @DrawableRes icon: Int?,
    changes: Boolean = true,
    onClick: () -> Unit,
) {
    ListRow(
        headline = stringResource(name),
        supporting = value,
        leading = icon?.let { { TonalIcon(it) } },
        onClick = onClick,
        onClickLabel = stringResource(R.string.settings_open),
        supportingChanges = changes,
    )
}
