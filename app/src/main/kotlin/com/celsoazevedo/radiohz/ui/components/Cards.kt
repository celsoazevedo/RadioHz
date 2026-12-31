package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.formatDuration
import com.celsoazevedo.radiohz.ui.format.formatSize
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.startEdge
import kotlin.time.Duration

/**
 * A station in the favourites grid: its logo as a large rounded square, its name under it, and a
 * playing badge while [playing]. A tap calls [onClick], which plays the station, so TalkBack says a
 * tap plays, or [onClickLabel] when given; [onLongClick], when given, is press and hold and
 * right-click. With [onClick] null, as in Favourites' reorder mode, neither does anything. It reads
 * as one item: the name, then "Playing now" while playing. The name takes at most two lines, ending
 * in an ellipsis when longer; screen readers get it in full, as the tile's own label. With
 * [ticked], not null while the grid's stations are being selected, it shows a tick over its logo's
 * top corner, filled while ticked and an empty circle otherwise, and tells screen readers whether
 * it is selected.
 */
@Composable
fun StationTile(
    station: Station,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    ticked: Boolean? = null,
    onClickLabel: String? = null,
) {
    val playingNow = stringResource(R.string.playing_now)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            modifier
                .then(
                    if (onClick == null) {
                        Modifier
                    } else {
                        Modifier.itemClickable(
                            onClick = onClick,
                            onClickLabel = onClickLabel ?: stringResource(R.string.play),
                            onLongClick = onLongClick,
                            onLongClickLabel = onLongClickLabel,
                            // Round the logo, not over it.
                            ringShape =
                                RingShape(corner = 16.dp, sides = -RingRoom, ends = -RingRoom),
                        )
                    },
                )
                // Named by its own label, the full name, rather than its name's text: a tile cut by
                // a scrolling grid's lower edge shows its logo but not its name, and services skip
                // text out of view, which would leave the tile with nothing to say.
                .semantics(mergeDescendants = true) {
                    contentDescription = station.name
                    if (playing) stateDescription = playingNow
                    if (ticked != null) selected = ticked
                }
                .padding(bottom = 4.dp),
    ) {
        Box {
            StationLogo(station, Modifier.fillMaxWidth().aspectRatio(1f), TileShape)
            // The badge comes and goes by a cross-fade, in its place (docs/design-system.md,
            // motion).
            CrossfadeContent(playing, Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp)) {
                if (it) {
                    PlayingIcon(
                        stationId = station.id,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier =
                            Modifier.fillMaxSize()
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .padding(5.dp),
                    )
                }
            }
            // The tick comes and goes with selecting, and fills as the tile is ticked, by a
            // cross-fade, in its place.
            CrossfadeContent(ticked, Modifier.align(Alignment.TopStart).padding(6.dp).size(28.dp)) {
                if (it != null) TileTick(it)
            }
        }
        Text(
            text = station.name,
            style = MaterialTheme.typography.bodyMediumEmphasized,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            // Said by the tile's label, so not said twice.
            modifier = Modifier.semantics { hideFromAccessibility() },
        )
    }
}

/**
 * A tile's tick over its logo: a tick on the accent colour while [ticked], as the playing badge is
 * drawn; otherwise an empty circle on the page's colour, so that it shows on any logo.
 */
@Composable
private fun TileTick(ticked: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Icon(
        painter =
            painterResource(
                if (ticked) R.drawable.ic_check else R.drawable.ic_radio_button_unchecked,
            ),
        contentDescription = null,
        tint = if (ticked) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier =
            Modifier.fillMaxSize()
                .background(if (ticked) scheme.primary else scheme.surface, CircleShape)
                .padding(if (ticked) 5.dp else 2.dp),
    )
}

/** How far outside a tile its focus ring is drawn: the ring's width, within the grid's gap. */
internal val RingRoom = 4.dp

/** The corners of a tile's logo, which is larger than a row's, so a smaller share of its size. */
private val TileShape = RoundedCornerShape(percent = 23)

/**
 * The Recordings storage card (docs/features/recordings.md): two small cards side by side. The
 * first holds the total size, then "n files · duration", and reads as one item. The second holds
 * the [folder] recordings go to, beside a folder icon, then the free space on its storage once
 * [freeBytes] is known, or "Not available" in its place while [notAvailable]; it is one button,
 * which [onOpenFolder] opens, as screen readers say ("Open the folder"). When either card would
 * have to break a word beside the other, or the folder's name would not fit on its line, as at
 * large text or in a narrow window, the folder's card goes under the other.
 */
@Composable
fun TotalCard(
    totalBytes: Long,
    files: Int,
    duration: Duration,
    freeBytes: Long?,
    folder: String,
    onOpenFolder: () -> Unit,
    modifier: Modifier = Modifier,
    notAvailable: Boolean = false,
) {
    val card: @Composable (index: Int, modifier: Modifier) -> Unit = { index, cardModifier ->
        if (index == 0) {
            TotalSizeCard(totalBytes, files, duration, cardModifier)
        } else {
            FolderCard(folder, freeBytes, notAvailable, onOpenFolder, cardModifier)
        }
    }
    // Beside a rail, the one gap between columns (docs/design-system.md, the shared lines).
    val beside = if (LocalWindowLayout.current.rail) Dimens.pageMargin else StorageCardGap
    SideBySideOrElse(
        count = 2,
        item = { card(it, Modifier) },
        gap = beside,
        modifier = modifier,
        sideBySide = {
            // As tall as each other, the taller's height.
            Row(
                horizontalArrangement = Arrangement.spacedBy(beside),
                modifier = Modifier.height(IntrinsicSize.Min),
            ) {
                card(0, Modifier.weight(1f).fillMaxHeight())
                card(1, Modifier.weight(1f).fillMaxHeight())
            }
        },
        otherwise = {
            Column(verticalArrangement = Arrangement.spacedBy(StorageCardGap)) {
                card(0, Modifier.fillMaxWidth())
                card(1, Modifier.fillMaxWidth())
            }
        },
    )
}

/** The total size, then "n files · duration", read as one item. */
@Composable
private fun TotalSizeCard(totalBytes: Long, files: Int, duration: Duration, modifier: Modifier) {
    val resources = LocalResources.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.largeIncreased,
        modifier = modifier.semantics(mergeDescendants = true) {},
    ) {
        Column(Modifier.padding(StorageCardPadding)) {
            Text(
                text = formatSize(resources, totalBytes),
                style = MaterialTheme.typography.titleLargeEmphasized,
            )
            Text(
                text =
                    stringResource(
                        R.string.files_and_duration,
                        formatCount(resources, R.plurals.files, files),
                        formatDuration(resources, duration),
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The [folder] beside a folder icon, then the free space once [freeBytes] is known, or "Not
 * available" while [notAvailable]: one button, which [onOpen] opens.
 */
@Composable
private fun FolderCard(
    folder: String,
    freeBytes: Long?,
    notAvailable: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val resources = LocalResources.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.largeIncreased,
        modifier = modifier,
    ) {
        Column(
            Modifier.itemClickable(
                    onClick = onOpen,
                    onClickLabel = stringResource(R.string.open_folder),
                    ringShape = MaterialTheme.shapes.largeIncreased,
                )
                .semantics { role = Role.Button }
                .padding(StorageCardPadding),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_folder),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = folder,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = startEdge,
                    modifier = WholeBeside,
                )
            }
            val space =
                when {
                    notAvailable -> stringResource(R.string.storage_not_available)
                    freeBytes != null ->
                        stringResource(R.string.free_space, formatSize(resources, freeBytes))
                    else -> null
                }
            if (space != null) {
                Text(
                    text = space,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** The room between the storage cards. */
private val StorageCardGap = 10.dp

/** The room inside each of the storage cards. */
private val StorageCardPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)

/**
 * Gives a text its whole width as its least width, so that [SideBySideOrElse], which asks whether
 * each item's least width fits its share, keeps it on one line beside the other: a folder's name
 * would otherwise wrap after its slash. Given less room, as when nothing is beside it, it wraps as
 * any text does.
 */
private object WholeBeside : LayoutModifier {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = measurable.maxIntrinsicWidth(height)
}
