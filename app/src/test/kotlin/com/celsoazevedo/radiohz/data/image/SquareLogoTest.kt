package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The square made of a picture that is not one (docs/design-system.md, station logos), on Android
 * 10 and 16.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 36])
class SquareLogoTest {
    @Test
    fun aSquareIsLeftAsItIs() {
        val logo = logo(300, 300, Rect(0, 100, 300, 200))

        assertSame(logo, squared(logo))
    }

    @Test
    fun aWideLogoTheMiddleWouldCutIsShownWholeWithAMarginInItsOwnColour() {
        assertShownWhole(squared(logo(400, 100, Rect(10, 20, 390, 80))), 380f / 60)
    }

    @Test
    fun aTallLogoTheMiddleWouldCutIsShownWholeWithAMarginInItsOwnColour() {
        assertShownWhole(squared(logo(100, 400, Rect(20, 10, 80, 390))), 60f / 380)
    }

    @Test
    fun aLogoAwayFromTheMiddleOfItsPictureIsShownInTheMiddle() {
        assertShownWhole(squared(logo(400, 100, Rect(10, 10, 210, 50))), 200f / 40)
    }

    /** As large as it is: with a margin wide enough already, it is not enlarged to fill one. */
    @Test
    fun aSmallLogoAwayFromTheMiddleIsNotEnlarged() {
        val shown = squared(logo(400, 100, Rect(20, 30, 60, 70)))

        assertEquals(100 to 100, shown.width to shown.height)
        assertNear(Rect(30, 30, 70, 70), contentOf(shown))
    }

    @Test
    fun aLogoTheMiddleHoldsWithItsMarginsIsItsMiddle() {
        val shown = squared(logo(400, 200, Rect(120, 20, 280, 180)))

        assertEquals(200 to 200, shown.width to shown.height)
        assertNear(Rect(20, 20, 180, 180), contentOf(shown))
    }

    /** Nothing of it would be cut, but it would touch the top and the bottom. */
    @Test
    fun aLogoTheMiddleHoldsWithoutAMarginIsGivenOne() {
        assertShownWhole(squared(logo(330, 300, Rect(30, 0, 300, 300))), 270f / 300)
    }

    /** One small enough to be drawn at its own size is not blurred by being moved. */
    @Test
    fun aSmallLogoShownWholeStaysSharp() {
        val shown = squared(logo(201, 50, Rect(10, 11, 190, 40)))

        val colours = HashSet<Int>()
        for (y in 0 until shown.height) for (x in 0 until shown.width) {
            colours += shown.getPixel(x, y)
        }
        assertEquals(setOf(BACKGROUND, MARK), colours)
    }

    /** Drawn to fill a square, and a pixel or two off one: a margin would only make it smaller. */
    @Test
    fun aPictureNearlySquareIsItsMiddleThoughItsLogoReachesTheEdges() {
        for ((width, height) in listOf(140 to 138, 138 to 140, 100 to 101)) {
            val picture = logo(width, height, Rect(0, 0, width, height / 2))
            val side = minOf(width, height)

            val shown = squared(picture)

            val middle =
                Bitmap.createBitmap(picture, (width - side) / 2, (height - side) / 2, side, side)
            assertTrue("$width by $height", shown.sameAs(middle))
        }
        // Past the two rims it is a shape of its own.
        assertShownWhole(squared(logo(140, 136, Rect(0, 20, 140, 116))), 140f / 96)
    }

    /** What lies around the plate is the background, not the plate that fills the edges. */
    @Test
    fun aPlateWithRoundedCornersIsShownWholeOnWhatLiesAroundIt() {
        val picture = logo(400, 150)
        val plate = Paint().apply { color = MARK }
        Canvas(picture).drawRoundRect(0f, 0f, 400f, 150f, 30f, 30f, plate)

        assertShownWhole(squared(picture), 400f / 150)
    }

    /** As lossy compression leaves a plain background: near one colour, not of it. */
    @Test
    fun aBackgroundThatVariesALittleIsStillOne() {
        val picture = logo(400, 100, Rect(10, 20, 390, 80))
        val random = Random(1)
        for (y in 0 until 100) for (x in 0 until 400) {
            if (picture.getPixel(x, y) != MARK) {
                picture.setPixel(x, y, Color.rgb(20 + random.nextInt(-12, 13), 60, 200))
            }
        }

        val shown = squared(picture)

        assertEquals(380f / WITHIN_MARGINS, shown.width.toFloat(), 4f)
        assertEquals(380f, contentOf(shown).width().toFloat(), 3f)
    }

    /** What differs from the background by less than lossy compression blurs is not a logo. */
    @Test
    fun aMarkTooFaintToTellFromItsBackgroundIsNotContent() {
        fun logoWith(mark: Int) =
            Bitmap.createBitmap(400, 100, Bitmap.Config.ARGB_8888).apply {
                eraseColor(BACKGROUND)
                Canvas(this).drawRect(Rect(10, 20, 390, 80), Paint().apply { color = mark })
            }

        val faint = squared(logoWith(Color.rgb(20 + 35, 60, 200)))
        val clear = squared(logoWith(Color.rgb(20 + 45, 60, 200)))

        assertEquals("Its middle", 100, faint.width)
        assertEquals("Whole", 380f / WITHIN_MARGINS, clear.width.toFloat(), 4f)
    }

    /** A picture with something else along its long edges, in two of its corners too. */
    @Test
    fun longEdgesOfSeveralColoursAreNotABackground() {
        val busy = logo(400, 100, Rect(0, 0, 100, 100), Rect(150, 40, 390, 60))
        val plain = logo(400, 100, Rect(0, 0, 40, 100), Rect(150, 40, 390, 60))

        assertEquals("Its middle", 100, squared(busy).width)
        assertTrue("Whole: the edges are plain but for a tenth", squared(plain).width > 400)
    }

    /** The strip left out at a picture's edges is a hundredth of its height, not of its copy's. */
    @Test
    fun aThinBannerKeepsTheLettersThatNearlyTouchItsEdges() {
        assertShownWhole(squared(logo(640, 32, Rect(50, 1, 590, 31))), 540f / 30)
    }

    /** The background is then found in the corners. */
    @Test
    fun aLogoThatReachesItsEdgesIsShownWhole() {
        val logo = logo(300, 200, Rect(40, 0, 300, 100), Rect(40, 100, 280, 200))

        assertShownWhole(squared(logo), 260f / 200)
    }

    /** Some logos have a line of another colour around them, left by scaling. */
    @Test
    fun aLineAroundALogoIsNeitherItsBackgroundNorShown() {
        val logo = logo(300, 200, Rect(20, 60, 280, 140))
        val line =
            Paint().apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
            }
        Canvas(logo).drawRect(0.5f, 0.5f, 299.5f, 199.5f, line)

        assertShownWhole(squared(logo), 260f / 80)
    }

    @Test
    fun aPictureWithoutAPlainBackgroundIsItsMiddle() {
        val photograph = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        val colours =
            LinearGradient(0f, 0f, 300f, 200f, Color.BLACK, Color.CYAN, Shader.TileMode.CLAMP)
        Canvas(photograph).drawPaint(Paint().apply { shader = colours })

        val shown = squared(photograph)

        assertTrue(shown.sameAs(Bitmap.createBitmap(photograph, 50, 0, 200, 200)))
    }

    @Test
    fun aPictureOfOneColourIsItsMiddle() {
        val shown = squared(logo(300, 200))

        assertEquals(200 to 200, shown.width to shown.height)
        assertEquals(BACKGROUND, shown.getPixel(100, 100))
    }

    @Test
    fun theSquareIsNoLargerThanALogoIsKept() {
        val shown = squared(logo(MAX_LOGO_SIDE, 640, Rect(0, 100, MAX_LOGO_SIDE, 540)))

        assertEquals(MAX_LOGO_SIDE to MAX_LOGO_SIDE, shown.width to shown.height)
    }

    @Test
    fun aPictureAPixelOrTwoHighGivesASquare() {
        for ((width, height) in listOf(1280 to 1, 1 to 1280, 1280 to 2, 3 to 2, 2 to 1)) {
            for (mark in listOf(Rect(), Rect(0, 0, width, 1))) {
                val shown = squared(logo(width, height, mark))

                assertEquals("$width by $height", shown.width, shown.height)
            }
        }
    }

    /**
     * That [shown] is a square on [BACKGROUND] with the whole of a logo of [ratio], its width to
     * its height, in its middle, and [LOGO_MARGIN] beside its longer side.
     */
    private fun assertShownWhole(shown: Bitmap, ratio: Float) {
        assertEquals("A square", shown.width, shown.height)
        val side = shown.width.toFloat()
        val content = contentOf(shown)
        assertEquals("Centred", side / 2, content.exactCenterX(), 2f)
        assertEquals("Centred", side / 2, content.exactCenterY(), 2f)
        val longer = maxOf(content.width(), content.height())
        assertEquals("The margins", side * (1 - 2 * LOGO_MARGIN), longer.toFloat(), 4f)
        assertEquals("Whole", ratio, content.width().toFloat() / content.height(), ratio * 0.05f)
        for (x in listOf(0, shown.width - 1)) for (y in listOf(0, shown.height - 1)) {
            assertEquals("Its own colour", BACKGROUND, shown.getPixel(x, y))
        }
    }

    private fun assertNear(expected: Rect, actual: Rect) {
        val apart =
            listOf(
                expected.left - actual.left,
                expected.top - actual.top,
                expected.right - actual.right,
                expected.bottom - actual.bottom,
            )
        assertTrue("$actual, not $expected", apart.all { abs(it) <= 2 })
    }

    /** Where [bitmap] is nearer [MARK] than [BACKGROUND]. */
    private fun contentOf(bitmap: Bitmap): Rect {
        val content = Rect()
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            if (Color.red(bitmap.getPixel(x, y)) > 128) content.union(x, y, x + 1, y + 1)
        }
        return content
    }

    private companion object {
        /** The share of the square's side a logo shown whole takes, between its margins. */
        const val WITHIN_MARGINS = 1 - 2 * LOGO_MARGIN

        val BACKGROUND = Color.rgb(20, 60, 200)
        val MARK = Color.rgb(250, 240, 20)

        /** A logo of [width] by [height] pixels: [marks] on a plain background. */
        fun logo(width: Int, height: Int, vararg marks: Rect): Bitmap =
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                eraseColor(BACKGROUND)
                val paint = Paint().apply { color = MARK }
                marks.forEach { Canvas(this).drawRect(it, paint) }
            }
    }
}
