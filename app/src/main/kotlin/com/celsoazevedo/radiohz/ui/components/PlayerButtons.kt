package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent

/**
 * The shapes and sizes of a player's buttons, from the side of its square side buttons, [side]
 * (docs/design-system.md, player): the back and forward 10-second buttons are filled tonal rounded
 * squares, their corners a share of their side; Play or Pause between them is a wide filled pill,
 * clearly larger. All in the proportion of 54 dp squares with 17 dp corners beside a pill of 136 by
 * 76 dp. Pressed, each button's corners shrink to a share of its height, as Material's buttons' do.
 * One definition for every player, so that each draws the same buttons at its own size; give a
 * [side] of at least 48 dp, which every button then keeps as its touch target.
 */
@Immutable
data class PlayerButtonSizes(val side: Dp) {
    /** A side button's rounded square, and its smaller corners while pressed. */
    val sideShapes: IconButtonShapes
        get() =
            IconButtonShapes(
                shape = RoundedCornerShape(side * SIDE_CORNER),
                pressedShape = RoundedCornerShape(side * PRESSED_CORNER),
            )

    /** A side button's icon. */
    val sideIcon: Dp
        get() = side * SIDE_ICON

    /** Play or Pause's width and height. */
    val playWidth: Dp
        get() = side * PLAY_WIDTH

    val playHeight: Dp
        get() = side * PLAY_HEIGHT

    /** Play or Pause's pill, its ends half its height, and its corners while pressed. */
    val playShapes: IconButtonShapes
        get() =
            IconButtonShapes(
                shape = RoundedCornerShape(percent = 50),
                pressedShape = RoundedCornerShape(playHeight * PRESSED_CORNER),
            )

    /** Play or Pause's icon. */
    val playIcon: Dp
        get() = playHeight * PLAY_ICON

    private companion object {
        /** 17 dp corners on a 54 dp square. */
        const val SIDE_CORNER = 17f / 54f

        /** Pressed, Material's medium button's corners: 12 dp on its 56 dp height. */
        const val PRESSED_CORNER = 12f / 56f

        /** A 24 dp icon on a 54 dp square. */
        const val SIDE_ICON = 24f / 54f

        /** A pill of 136 by 76 dp beside 54 dp squares. */
        const val PLAY_WIDTH = 136f / 54f
        const val PLAY_HEIGHT = 76f / 54f

        /** A 32 dp icon on a 76 dp pill. */
        const val PLAY_ICON = 32f / 76f
    }
}

/**
 * The large Play or Pause button, filled in the accent colour, the pill of a player's [sizes]:
 * Pause while [offersPause], Play otherwise, labelled with the action it performs. Now playing's
 * and Recordings' players.
 */
@Composable
fun FilledPlayPauseButton(
    offersPause: Boolean,
    onClick: () -> Unit,
    sizes: PlayerButtonSizes,
    modifier: Modifier = Modifier,
) {
    // Labelled on the button, so that it reads one label while its icon cross-fades.
    val label = stringResource(if (offersPause) R.string.pause else R.string.play)
    FilledIconButton(
        onClick = onClick,
        shapes = sizes.playShapes,
        modifier =
            modifier.size(sizes.playWidth, sizes.playHeight).semantics {
                contentDescription = label
            },
    ) {
        PlayPauseIcon(offersPause, Modifier.size(sizes.playIcon))
    }
}

/**
 * Pause's filled icon while [offersPause], Play's otherwise, cross-fading in place as it changes. A
 * picture only: its button is labelled with the action.
 */
@Composable
internal fun PlayPauseIcon(offersPause: Boolean, modifier: Modifier = Modifier) {
    CrossfadeContent(offersPause) { pause ->
        Icon(
            painterResource(
                if (pause) R.drawable.ic_pause_filled else R.drawable.ic_play_arrow_filled,
            ),
            contentDescription = null,
            modifier = modifier,
        )
    }
}
