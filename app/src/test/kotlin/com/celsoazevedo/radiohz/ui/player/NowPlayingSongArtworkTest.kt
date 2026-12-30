package com.celsoazevedo.radiohz.ui.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.asImage
import com.celsoazevedo.radiohz.data.image.FakeLogoStore.Companion.LOGO_COLOUR
import com.celsoazevedo.radiohz.data.image.FakeLogoStore.Companion.square
import com.celsoazevedo.radiohz.data.image.SongArtwork
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The picture a station sends for the song on air, in place of its logo in Now playing, on every
 * layout, and in the mini player (docs/features/player.md, what it shows): nothing else on the page
 * changes with it, for the eye or for a screen reader, and the chip over it stays readable.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class NowPlayingSongArtworkTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private val images = graph.logoStore.apply { pictures[PICTURE] = square(Color.RED) }

    private val station = SampleData.harbourJazz

    private var state: PlayerState by graph.player.state::value

    private fun bounds(tag: String): Rect =
        compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun page(): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

    /** The colour in the middle of the artwork, a little below its upper edge. */
    private fun artwork(): Int =
        bounds(ARTWORK_TAG).let { page().getPixel(it.center.x.toInt(), it.top.toInt() + 12) }

    /**
     * Shows Now playing with the station's logo, then with the song's picture, then with the logo
     * again: the artwork shows each, and nothing else on the page changes, to the pixel.
     */
    private fun assertOnlyTheArtworkChanges(
        layout: WindowLayout = WindowLayout(),
        pane: Boolean = false,
    ) {
        state = SampleData.playing
        compose.showNowPlaying(graph, layout = layout, pane = pane)
        val withLogo = page()
        val artwork = bounds(ARTWORK_TAG)
        val chip = bounds(ARTWORK_CHIP_TAG)
        assertEquals(LOGO_COLOUR, artwork())

        state = SampleData.playing.copy(songArtwork = PICTURE)
        compose.waitForIdle()

        assertEquals(Color.RED, artwork())
        assertEquals(artwork, bounds(ARTWORK_TAG))
        assertEquals(chip, bounds(ARTWORK_CHIP_TAG))
        assertSameOutside(artwork, withLogo, page())

        state = SampleData.playing
        compose.waitForIdle()
        assertTrue("not the logo as it was", withLogo.sameAs(page()))
    }

    private fun assertSameOutside(artwork: Rect, before: Bitmap, after: Bitmap) {
        val changed = artwork.inflate(1f)
        for (y in 0 until before.height) {
            for (x in 0 until before.width) {
                if (changed.contains(Offset(x.toFloat(), y.toFloat()))) continue
                assertEquals("the page at $x, $y", before.getPixel(x, y), after.getPixel(x, y))
            }
        }
    }

    @Test fun onThePage() = assertOnlyTheArtworkChanges()

    @Test
    @Config(qualifiers = "w700dp-h1000dp")
    fun inTheCentredColumn() = assertOnlyTheArtworkChanges(WindowLayout(width = WidthClass.Medium))

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun inThePane() = assertOnlyTheArtworkChanges(pane = true)

    @Test
    @Config(qualifiers = "w640dp-h340dp")
    fun inTwoColumns() =
        assertOnlyTheArtworkChanges(WindowLayout(width = WidthClass.Medium, short = true))

    @Test fun onTheTabletop() = assertOnlyTheArtworkChanges(WindowLayout(tabletop = true))

    /** Never the picture of the song the station left was playing. */
    @Test
    fun aSavedRecordingShowsItsStationsLogo() {
        state = SampleData.playing.copy(songArtwork = PICTURE)
        compose.showNowPlaying(graph)
        compose.waitForIdle()

        val recording = SampleData.recordingAac.copy(station = SampleData.harbourJazz)
        state = SampleData.playingRecording.copy(item = PlayerItem.SavedRecording(recording))
        compose.waitForIdle()

        assertEquals(LOGO_COLOUR, artwork())
        assertEquals(listOf(SongArtwork(station, PICTURE), station), images.asked)
    }

    /** The picture is decorative, as the logo is: a screen reader meets the same stops. */
    @Test
    fun aScreenReaderReadsThePageAsWithTheLogo() {
        state = SampleData.playing
        compose.showNowPlaying(graph)
        val stops = compose.screenReaderStops()

        state = SampleData.playing.copy(songArtwork = PICTURE)
        compose.waitForIdle()

        assertEquals(stops, compose.screenReaderStops())
    }

    /**
     * Over any picture, the chip is the same to the pixel: it is drawn whole, its ring and its pill
     * opaque, so what is under it changes neither its label's contrast nor its edge's.
     */
    @Test
    fun theChipIsTheSameOverALightADarkAndABusyPicture() {
        val pictures = listOf(square(Color.WHITE), square(Color.BLACK), busy().asImage())
        pictures.forEachIndexed { index, picture -> images.pictures["$PICTURE?$index"] = picture }
        state = SampleData.playing.copy(songArtwork = "$PICTURE?0")
        compose.showNowPlaying(graph)

        val chips =
            pictures.indices.map {
                state = SampleData.playing.copy(songArtwork = "$PICTURE?$it")
                compose.waitForIdle()
                chip()
            }

        // It is drawn: the label's colour and the pill's, at least, and the ring's.
        assertTrue(chips.first().distinct().size > 3)
        assertEquals(chips[0], chips[1])
        assertEquals(chips[0], chips[2])
    }

    /** The pixels of the chip between its round ends, ring included. */
    private fun chip(): List<Int> {
        val bounds = bounds(ARTWORK_CHIP_TAG)
        val image = page()
        val end = (bounds.height / 2).toInt() + 1
        val top = bounds.top.toInt() + 1
        val bottom = bounds.bottom.toInt() - 1
        return (top until bottom).flatMap { y ->
            (bounds.left.toInt() + end until bounds.right.toInt() - end).map {
                image.getPixel(it, y)
            }
        }
    }

    /** A picture of thin stripes in strong colours. */
    private fun busy(): Bitmap {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val colours = listOf(Color.WHITE, Color.BLACK, Color.YELLOW, Color.MAGENTA)
        for (x in 0 until 256 step 4) {
            val paint = Paint().apply { color = colours[x / 4 % colours.size] }
            canvas.drawRect(x.toFloat(), 0f, x + 4f, 256f, paint)
        }
        return bitmap
    }

    /**
     * In the app, the mini player shows the picture too, in the logo's place, and the logo again
     * once the station sends none; Now playing opened from it shows the picture as well.
     */
    @Test
    fun theMiniPlayerShowsItToo() {
        graph.withHomeSections()
        state = SampleData.playing.copy(songArtwork = PICTURE)
        compose.setContent { RadioHzApp(graph) }
        compose.waitForIdle()
        assertEquals(Color.RED, miniPlayerLogo())
        val height = compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode().size

        state = SampleData.playing.copy(song = SongState.Known(Song("News", null, null)))
        compose.waitForIdle()

        assertEquals(LOGO_COLOUR, miniPlayerLogo())
        assertEquals(
            height,
            compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode().size,
        )
        assertTrue(station in images.asked)
    }

    /**
     * A switch of station with [colour] read on each frame: the logo of the one left stays until
     * the next one's has loaded, which then fades in over it, nothing behind them ever showing.
     */
    private fun assertTheLogoFadesIntoTheNextStations(colour: () -> Int) {
        val other = SampleData.nowherePop
        images.logos[station.favicon] = square(Color.RED)
        images.logos[other.favicon] = square(Color.GREEN)
        compose.waitForIdle()
        assertEquals(Color.RED, colour())
        compose.mainClock.autoAdvance = false

        state = SampleData.playing.copy(item = PlayerItem.LiveStation(other))
        val frames =
            List(40) {
                compose.waitForIdle()
                compose.mainClock.advanceTimeByFrame()
                colour()
            }

        assertEquals(Color.GREEN, frames.last())
        assertTrue("no fade", frames.distinct().size > 2)
        frames.forEach {
            val name = Integer.toHexString(it)
            assertEquals("$name shows something else", 0, Color.blue(it))
            assertEquals("$name lets something through", 255, Color.red(it) + Color.green(it), 3)
        }
    }

    private fun assertEquals(message: String, expected: Int, actual: Int, within: Int) =
        assertTrue(message, abs(expected - actual) <= within)

    private fun showLogosInColour() {
        images.logos[station.favicon] = square(Color.RED)
        state = SampleData.playing
    }

    /** Another station played from a list, on a phone. */
    @Test
    fun theMiniPlayersLogoFadesIntoTheNextStations() {
        showLogosInColour()
        graph.withHomeSections()
        compose.setContent { RadioHzApp(graph) }
        assertTheLogoFadesIntoTheNextStations(::miniPlayerLogo)
    }

    /** Another station played from the page beside the pane. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun thePanesArtworkFadesIntoTheNextStations() {
        showLogosInColour()
        graph.withHomeSections()
        compose.setContent { RadioHzApp(graph) }
        assertTheLogoFadesIntoTheNextStations(::artwork)
    }

    /** Another station from outside the app while the page is open, as by an alarm. */
    @Test
    fun thePagesArtworkFadesIntoTheNextStations() {
        showLogosInColour()
        compose.showNowPlaying(graph)
        assertTheLogoFadesIntoTheNextStations(::artwork)
    }

    @Test
    @Config(qualifiers = "w640dp-h340dp")
    fun inTwoColumnsTheArtworkFadesIntoTheNextStations() {
        showLogosInColour()
        compose.showNowPlaying(graph, layout = WindowLayout(short = true))
        assertTheLogoFadesIntoTheNextStations(::artwork)
    }

    @Test
    fun onTheTabletopTheArtworkFadesIntoTheNextStations() {
        showLogosInColour()
        compose.showNowPlaying(graph, layout = WindowLayout(tabletop = true))
        assertTheLogoFadesIntoTheNextStations(::artwork)
    }

    /** The colour at the upper part of the mini player's logo. */
    private fun miniPlayerLogo(): Int {
        val bounds = compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode().boundsInRoot
        return page().getPixel(bounds.left.toInt() + 8 + 22, bounds.top.toInt() + 8 + 6)
    }

    private companion object {
        const val PICTURE = "https://pictures.example/cover.jpg"
    }
}
