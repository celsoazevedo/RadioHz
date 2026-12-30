package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * The sky behind the ringing alarm (docs/features/alarms.md, over the lock screen), one for each
 * part of the day, by fixed hours: the app does not know where the user is, and so not when the sun
 * rises there. Each has colours of its own, the same in every theme: what is drawn on them is white
 * or [soft], and only Stop takes the theme's colours. `RingingScreenTest` checks the contrast.
 */
internal enum class Sky(
    /** The hour it begins at; it lasts until the next one's. */
    private val from: Int,
    /** The colours from the top down, each at its part of the sky's height. */
    val colours: List<Pair<Float, Color>>,
    val farHill: Color,
    /** The hill in front, behind the buttons. */
    val nearHill: Color,
    /** The station's card. */
    val card: Color,
    /** Snooze and Keep listening. */
    val button: Color,
    /** Text that says less than the white one. */
    val soft: Color,
    /** The sun, or the moon. */
    val light: Light,
    val clouds: List<Cloud> = emptyList(),
) {
    Dawn(
        from = 5,
        listOf(
            0f to Color(0xFF143A66),
            0.2f to Color(0xFF2F639C),
            0.36f to Color(0xFFE79A78),
            0.46f to Color(0xFFFFD59A),
        ),
        farHill = Color(0xFF17304D),
        nearHill = Color(0xFF0B1A2B),
        card = Color(0xFF14243A),
        button = Color(0xFF2B4161),
        soft = Color(0xFFC3D2E4),
        light = Light(Color(0xFFFFD27A), size = 160.dp, from = 0.dp, to = 80.dp),
    ),
    Morning(
        from = 8,
        listOf(
            0f to Color(0xFF14508C),
            0.22f to Color(0xFF2F78B8),
            0.42f to Color(0xFF8CC6E8),
            0.52f to Color(0xFFD3ECF6),
        ),
        farHill = Color(0xFF2C6470),
        nearHill = Color(0xFF10303C),
        card = Color(0xFF17353F),
        button = Color(0xFF2C505D),
        soft = Color(0xFFC2D9DE),
        light = Light(Color(0xFFFFE07F), size = 66.dp, from = 0.dp, to = 78.dp, across = 0.22f),
        clouds = listOf(Cloud(width = 104.dp, shown = 34.dp, across = 0.82f)),
    ),
    Afternoon(
        from = 12,
        listOf(
            0f to Color(0xFF1A4F9C),
            0.22f to Color(0xFF2F70BF),
            0.38f to Color(0xFF79AEDE),
            0.54f to Color(0xFFF6E3B8),
        ),
        farHill = Color(0xFF3F6B52),
        nearHill = Color(0xFF14302A),
        card = Color(0xFF1A3A32),
        button = Color(0xFF305449),
        soft = Color(0xFFC5DCD3),
        light = Light(Color(0xFFFFD75E), size = 66.dp, from = 0.dp, to = 78.dp, across = 0.78f),
        clouds =
            listOf(
                Cloud(width = 132.dp, shown = 44.dp, across = 0.22f),
                Cloud(width = 84.dp, shown = 28.dp, across = 0.88f),
            ),
    ),
    Evening(
        from = 17,
        listOf(
            0f to Color(0xFF2A1F55),
            0.18f to Color(0xFF6D3A80),
            0.32f to Color(0xFFD9576B),
            0.45f to Color(0xFFFFAB66),
        ),
        farHill = Color(0xFF4A2850),
        nearHill = Color(0xFF1F1231),
        card = Color(0xFF2D1D3D),
        button = Color(0xFF48345E),
        soft = Color(0xFFDAC8E0),
        // The sun goes down.
        light = Light(Color(0xFFFF9A4F), size = 160.dp, from = 84.dp, to = 44.dp),
    ),
    Night(
        from = 21,
        listOf(
            0f to Color(0xFF050914),
            0.3f to Color(0xFF0C1833),
            0.58f to Color(0xFF24386A),
        ),
        farHill = Color(0xFF16233F),
        nearHill = Color(0xFF0B1424),
        card = Color(0xFF16223B),
        button = Color(0xFF2A3856),
        soft = Color(0xFFB9C5DE),
        light = Light(Color(0xFFEEF1FA), size = 60.dp, from = 0.dp, to = 74.dp),
    );

    /**
     * The sun or the moon: its [size], how much of it stands over the station's card, [from] as the
     * alarm begins [to] once its volume has risen, and its place [across] the card.
     */
    class Light(
        val colour: Color,
        val size: Dp,
        val from: Dp,
        val to: Dp,
        val across: Float = 0.5f,
    )

    /** A cloud, [shown] over the station's card, its middle [across] it. */
    class Cloud(val width: Dp, val shown: Dp, val across: Float)

    companion object {
        /** The sky at [time]; the night goes on past midnight. */
        fun at(time: LocalTime): Sky = entries.lastOrNull { time.hour >= it.from } ?: Night
    }
}

/**
 * The most of the sky's height that may lie above the foot of the time: below it the colours are
 * too light for the white digits.
 */
internal const val DIGITS_FOOT = 0.225f

/**
 * Draws [sky] with its hills, and by night its stars, which leave [day] and [time] free, the bounds
 * of the texts on it. The sky is stretched where the time would reach its light part.
 */
@Composable
internal fun Modifier.sky(sky: Sky, day: () -> Rect, time: () -> Rect): Modifier {
    val stars = remember { stars() }
    return drawBehind {
        val digits = time()
        drawRect(
            Brush.verticalGradient(
                *sky.colours.toTypedArray(),
                endY = maxOf(size.height, digits.bottom / DIGITS_FOOT),
            ),
        )
        if (sky == Sky.Night) {
            val texts = listOf(day(), digits).map { it.inflate(4.dp.toPx()) }
            stars.forEach { star(it, texts) }
        }
        hill(sky.farHill, 46f, -14f, 90f, 190f, 30f, 22f)
        hill(sky.nearHill, 74f, 26f, 120f, 220f, 62f, 58f)
    }
}

/** A star: its place in dp from the page's top start, and how large and bright it is. */
private class Star(val x: Float, val y: Float, val radius: Float, val alpha: Float)

/** The stars, the same on every page: enough for the top of a large tablet. */
private fun stars(): List<Star> {
    val random = Random(7)
    return List(600) {
        Star(
            x = random.nextFloat() * 1_600,
            y = random.nextFloat() * 700,
            radius = 0.7f + random.nextFloat() * 0.8f,
            alpha = 0.5f + random.nextFloat() * 0.4f,
        )
    }
}

private fun DrawScope.star(star: Star, texts: List<Rect>) {
    val at = Offset(star.x.dp.toPx(), star.y.dp.toPx())
    if (at.x > size.width || at.y > size.height || texts.any { at in it }) return
    drawCircle(Color.White, star.radius.dp.toPx(), at, star.alpha)
}

/**
 * A hill across the page: in a field of 360 by 340 that takes the lower [HILLS] of it, from [start]
 * at the left over a crest at [crestX], [crest], to [dipX], [dip], and up or down to [end].
 */
private fun DrawScope.hill(
    colour: Color,
    start: Float,
    crest: Float,
    crestX: Float,
    dipX: Float,
    dip: Float,
    end: Float,
) {
    val height = size.height * HILLS
    fun x(x: Float) = x / 360 * size.width
    fun y(y: Float) = size.height - height + y / 340 * height
    drawPath(
        Path().apply {
            moveTo(0f, y(start))
            quadraticTo(x(crestX), y(crest), x(dipX), y(dip))
            // The curve goes on as it came.
            quadraticTo(x(2 * dipX - crestX), y(2 * dip - crest), x(360f), y(end))
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        },
        colour,
    )
}

/** How much of the page the hills take. */
private const val HILLS = 0.565f

/**
 * Draws what stands over the station's card in the room between it and the time, which this
 * modifies: the sun or the moon, as high as [risen] says, from 0 to 1, and the clouds. They come up
 * from behind the card, whose rounded corners they show behind, and never reach the time: with less
 * room they stay lower, and the sun or the moon is left out with less than [leastRoom]. Each frame
 * of the rise draws this alone, in a layer of its own, at 30 a second.
 */
@Composable
internal fun Modifier.overTheCard(sky: Sky, leastRoom: Dp, risen: () -> Float): Modifier {
    val sun = remember { sun() }
    val moon = remember { moon() }
    val cloud = remember { cloud() }
    val shape = if (sky == Sky.Night) moon else sun
    val rising by remember(risen) { derivedStateOf { risen() < 1f } }
    return preferredFrameRate(if (rising) 30f else 0f).graphicsLayer().drawBehind {
        val room = size.height
        clipRect(bottom = room + CardCorner.toPx()) {
            val light = sky.light
            val stands = lerp(light.from.toPx(), light.to.toPx(), risen()).coerceAtMost(room)
            if (stands > 0 && room >= leastRoom.toPx()) {
                val side = light.size.toPx()
                translate(size.width * light.across - side / 2, room - stands) {
                    scale(side, pivot = Offset.Zero) { drawPath(shape, light.colour) }
                }
            }
            sky.clouds.forEach {
                val width = it.width.toPx()
                val shown = it.shown.toPx()
                if (shown <= room) {
                    translate(size.width * it.across - width / 2, room - shown) {
                        scale(width, pivot = Offset.Zero) { drawPath(cloud, Color.White) }
                    }
                }
            }
        }
    }
}

/** The corners of the station's card. */
internal val CardCorner = 32.dp

/** A sun with twelve soft rays in a square of 1. */
private fun sun() =
    Path().apply {
        val points = 240
        repeat(points) {
            val angle = 2 * PI * it / points
            val radius = 0.46 + 0.04 * cos(12 * angle)
            val x = (0.5 + radius * sin(angle)).toFloat()
            val y = (0.5 - radius * cos(angle)).toFloat()
            if (it == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

/** A crescent in a square of 1. */
private fun moon(): Path {
    val whole = Path().apply { addOval(Rect(Offset(0.5f, 0.5f), 0.5f)) }
    val shadow = Path().apply { addOval(Rect(Offset(0.8f, 0.24f), 0.4f)) }
    return Path.combine(PathOperation.Difference, whole, shadow)
}

/** A cloud 1 wide, flat below. */
private fun cloud(): Path {
    val base =
        Path().apply {
            addRoundRect(RoundRect(Rect(Offset(0f, 0.12f), Size(1f, 0.3f)), radiusX = 0.15f, 0.15f))
        }
    return listOf(Rect(Offset(0.36f, 0.22f), 0.22f), Rect(Offset(0.68f, 0.24f), 0.16f)).fold(
        base,
    ) { cloud, puff ->
        Path.combine(PathOperation.Union, cloud, Path().apply { addOval(puff) })
    }
}
