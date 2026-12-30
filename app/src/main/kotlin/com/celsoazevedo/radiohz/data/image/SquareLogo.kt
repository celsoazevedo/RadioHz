package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import coil3.size.Scale
import coil3.size.Size
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The longer side of the small copy a picture's background and content are found in, at least. */
private const val SQUARE_SAMPLE_SIDE = 256

/** The margin on each side of a logo shown whole, as a share of the square's side. */
internal const val LOGO_MARGIN = 0.06f

/**
 * How far in from its edges a picture is read and drawn, as a share of its shorter side: past the
 * line of another colour that scaling leaves around some logos.
 */
private const val RIM = 0.01f

/**
 * The share of its shorter side, one in this many, that a picture's longer side may be longer by
 * for the picture to be taken as a square: what its two rims hold. A logo drawn to fill a square is
 * often a pixel or two off one, and is its middle, as a square logo is itself.
 */
private const val NEARLY_SQUARE = 50

/** The side of the corners compared to find a background, as a share of the shorter side. */
private const val CORNER = 0.03f

/** The most a channel of the background differs from its colour, from 0 to 255. */
private const val BACKGROUND_TOLERANCE = 16

/** The share of the long edges that has one colour when that colour is the background. */
private const val PLAIN_EDGE = 0.85f

/** What a channel must differ from the background by to be content, past what JPEG blurs. */
private const val CONTENT_DIFFERENCE = 40

/**
 * [picture] as the square that shows for it (docs/design-system.md, station logos), itself when it
 * is one. That is its middle, unless a logo on a plain background would be cut there, or reach into
 * its margins: then the whole logo, centred, with [LOGO_MARGIN] around it in the colour of its
 * background. A picture without a plain background, as a photograph, has nothing to continue around
 * it, and one that is [NEARLY_SQUARE] is drawn as a square is.
 */
internal fun squared(picture: Bitmap): Bitmap {
    val width = picture.width
    val height = picture.height
    if (width == height) return picture
    val side = min(width, height)
    val middle = {
        Bitmap.createBitmap(picture, (width - side) / 2, (height - side) / 2, side, side)
    }
    if (abs(width - height) <= side / NEARLY_SQUARE) return middle()

    val small = halvedFor(picture, SAMPLE_SIZE, Scale.FIT)
    // From the sample's pixels to the picture's.
    val toPicture = width.toFloat() / small.width
    val rim = max(1, (side * RIM).roundToInt()).coerceAtMost((side - 1) / 2)
    val sample = Sample(small, rim = ceil(rim / toPicture).toInt())
    if (small !== picture) small.recycle()
    val background = sample.background()
    val content = background?.let(sample::contentPastTheMiddle)
    if (background == null || content == null) return middle()

    val longer = max(content.width(), content.height()) * toPicture
    val frame = max(side, (longer / WITHIN_MARGINS).roundToInt())
    val shownSide = min(frame, MAX_LOGO_SIDE)
    val shown = Bitmap.createBitmap(shownSide, shownSide, Bitmap.Config.ARGB_8888)
    val source = Rect(rim, rim, width - rim, height - rim)
    val place =
        RectF(source).apply {
            // By whole pixels, so that a small logo, drawn at its own size, stays sharp.
            offset(
                (frame / 2f - content.exactCenterX() * toPicture).roundToInt().toFloat(),
                (frame / 2f - content.exactCenterY() * toPicture).roundToInt().toFloat(),
            )
            val scale = shownSide / frame.toFloat()
            set(left * scale, top * scale, right * scale, bottom * scale)
        }
    Canvas(shown).apply {
        drawColor(background)
        drawBitmap(picture, source, place, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    // Opaque, as a picture put on its background is.
    shown.setHasAlpha(picture.hasAlpha())
    return shown
}

private val SAMPLE_SIZE = Size(SQUARE_SAMPLE_SIDE, SQUARE_SAMPLE_SIDE)

/** The share of the square's side a logo shown whole takes, between its margins. */
private const val WITHIN_MARGINS = 1 - 2 * LOGO_MARGIN

/**
 * The pixels of a small copy of a picture, to find its background and its content in, read from
 * [rim] pixels in from its edges.
 */
private class Sample(bitmap: Bitmap, rim: Int) {
    val width = bitmap.width
    val height = bitmap.height
    private val pixels =
        IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
    private val shorter = min(width, height)

    private val rim = rim.coerceAtMost((shorter - 1) / 2)

    /** The [part] of the shorter side, a pixel at least. */
    private fun share(part: Float) = max(1, (shorter * part).roundToInt())

    private fun colours(columns: IntRange, rows: IntRange) = rows.flatMap { y ->
        columns.map { x -> pixels[y * width + x] }
    }

    /**
     * The colour the picture's background has, or null when it has no plain one: the colour three
     * of its corners share, which is what lies around a logo, a plate with rounded corners too, or
     * else the colour of almost all of its two long edges, for a logo that reaches into a corner.
     */
    fun background(): Int? {
        val columns = rim until width - rim
        val rows = rim until height - rim
        val corner = share(CORNER)
        val corners =
            listOf(rows.take(corner), rows.toList().takeLast(corner)).flatMap { down ->
                listOf(columns.take(corner), columns.toList().takeLast(corner)).map { across ->
                    middleOf(colours(across.first()..across.last(), down.first()..down.last()))
                }
            }
        corners
            .firstOrNull { colour ->
                corners.count { difference(it, colour) <= BACKGROUND_TOLERANCE } >= 3
            }
            ?.let {
                return it
            }

        val edges =
            if (width > height) {
                colours(columns, rows.first..rows.first) + colours(columns, rows.last..rows.last)
            } else {
                colours(columns.first..columns.first, rows) +
                    colours(columns.last..columns.last, rows)
            }
        val edge = middleOf(edges)
        val plain = edges.count { difference(it, edge) <= BACKGROUND_TOLERANCE }
        return edge.takeIf { plain >= edges.size * PLAIN_EDGE }
    }

    /**
     * Where the content on [background] is, everything of another colour, or null when the
     * picture's middle square holds it all within its margins.
     */
    fun contentPastTheMiddle(background: Int): Rect? {
        val content = Rect(width, height, 0, 0)
        for (y in rim until height - rim) for (x in rim until width - rim) {
            if (difference(pixels[y * width + x], background) > CONTENT_DIFFERENCE) {
                content.left = min(content.left, x)
                content.top = min(content.top, y)
                content.right = max(content.right, x + 1)
                content.bottom = max(content.bottom, y + 1)
            }
        }
        val margin = (shorter * LOGO_MARGIN).toInt()
        val left = (width - shorter) / 2 + margin
        val top = (height - shorter) / 2 + margin
        val kept = Rect(left, top, width - left, height - top)
        return content.takeUnless { it.isEmpty || kept.contains(it) }
    }
}

/** The colour whose channels are the middle values of those of [colours], which are not empty. */
private fun middleOf(colours: List<Int>): Int =
    CHANNELS.fold(0) { colour, shift ->
        colour or (colours.map { it.channel(shift) }.sorted()[colours.size / 2] shl shift)
    }

/** The largest difference between a channel of [one] and of [other], transparency included. */
private fun difference(one: Int, other: Int): Int {
    var largest = 0
    for (shift in CHANNELS) {
        largest = max(largest, abs(one.channel(shift) - other.channel(shift)))
    }
    return largest
}

/** The bits each channel of a colour starts at: blue, green, red and alpha. */
private val CHANNELS = intArrayOf(0, 8, 16, 24)

private fun Int.channel(shift: Int) = (this ushr shift) and 0xFF
