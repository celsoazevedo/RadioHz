package com.celsoazevedo.radiohz.data.image

import com.celsoazevedo.radiohz.R
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/design-system.md, station logos: the radio icon on a colour derived from the station. */
class NoLogoTest {
    @Test
    fun theIconIsTheStationsTabsFilledRadioInWhiteAtHalfTheSide() {
        assertEquals(R.drawable.ic_radio_filled, NO_LOGO_ICON)
        assertEquals(0xFFFFFFFF.toInt(), NO_LOGO_ICON_COLOUR)
        assertEquals(0.5f, NO_LOGO_ICON_SHARE, 0f)
    }

    @Test
    fun aStationAlwaysGetsTheSameColour() {
        val id = "960e57c5-0601-11e8-ae97-52543be04c81"

        assertEquals(noLogoColour(id), noLogoColour(id))
        assertTrue(noLogoColour(id) in NO_LOGO_COLOURS)
    }

    /** The colours and the way a station is given one are those stations have always had. */
    @Test
    fun aStationKeepsTheColourItHad() {
        assertEquals(0xFF8A6A1F.toInt(), noLogoColour("960e57c5-0601-11e8-ae97-52543be04c81"))
        assertEquals(0xFF15767A.toInt(), noLogoColour("station-0"))
        assertEquals(0xFF2E3A46.toInt(), noLogoColour("station-1"))
    }

    /** Spread over many stations, every colour is used. */
    @Test
    fun stationsSpreadOverEveryColour() {
        val used = (0 until 1000).map { noLogoColour("station-$it") }.toSet()

        assertEquals(NO_LOGO_COLOURS.toSet(), used)
    }

    /** The icon meets the contrast target for graphics, 3:1, on every colour (docs/quality.md). */
    @Test
    fun theIconHasAContrastOfAtLeastThreeOnEveryColour() {
        val icon = luminance(NO_LOGO_ICON_COLOUR)
        NO_LOGO_COLOURS.forEach { colour ->
            val contrast = (icon + 0.05) / (luminance(colour) + 0.05)
            assertTrue("%08X has contrast %.2f".format(colour, contrast), contrast >= 3.0)
        }
    }

    /** No colour is red, which the app keeps for recording (docs/design-system.md, colour). */
    @Test
    fun noColourIsRed() {
        NO_LOGO_COLOURS.forEach { colour ->
            val hue = hue(colour)
            assertTrue("%08X has hue %.0f".format(colour, hue), hue in 15.0..345.0)
        }
    }

    /** WCAG 2.2 relative luminance. */
    private fun luminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** Hue in degrees, 0 to 360, of an ARGB colour. */
    private fun hue(argb: Int): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val max = maxOf(r, g, b)
        val delta = max - minOf(r, g, b)
        if (delta == 0.0) return 180.0
        val h =
            when (max) {
                r -> ((g - b) / delta).mod(6.0)
                g -> (b - r) / delta + 2
                else -> (r - g) / delta + 4
            }
        return h * 60
    }
}
