package com.celsoazevedo.radiohz.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.image.FakeLogoStore.Companion.square
import com.celsoazevedo.radiohz.data.image.SongArtwork
import com.celsoazevedo.radiohz.data.image.noLogoColour
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Shows [PlayerLogo] and reads what it draws, for the tests below. */
abstract class PlayerLogoCases {
    abstract val compose: ComposeContentTestRule

    protected val images =
        FakeLogoStore().apply {
            pictures[FIRST] = square(Color.RED)
            pictures[SECOND] = square(Color.GREEN)
        }

    /** Stations whose logos are one colour each. */
    protected val redLogo = withLogo("red", Color.RED)
    protected val greenLogo = withLogo("green", Color.GREEN)
    protected val blueLogo = withLogo("blue", Color.BLUE)

    /** A station named [name] whose logo is all [colour]. */
    private fun withLogo(name: String, colour: Int): Station {
        val address = "https://logos.example/$name.png"
        images.logos[address] = square(colour)
        return SampleData.harbourJazz.copy(id = name, name = name, favicon = address)
    }

    /** A station with no logo address. */
    protected val noLogo = SampleData.harbourJazz.copy(favicon = "")

    protected var station by mutableStateOf(SampleData.harbourJazz)
    protected var artwork by mutableStateOf<String?>(null)

    /** Which time the player is opened: another value opens it anew. */
    protected var opening by mutableStateOf(0)

    /** The page's logos that failed. */
    protected val failed = mutableSetOf<String>()

    protected fun show(address: String? = null) {
        artwork = address
        compose.setContent {
            CompositionLocalProvider(
                LocalLogoLoader provides images.imageLoader,
                LocalFailedLogos provides failed,
            ) {
                key(opening) {
                    PlayerLogo(station, artwork, Modifier.size(100.dp).testTag(TAG))
                }
            }
        }
    }

    protected fun image(): Bitmap = compose.onNodeWithTag(TAG).captureToImage().asAndroidBitmap()

    /** The colour beside the middle, off the radio icon. */
    protected fun colour(): Int = image().getPixel(50, 10)

    /** The request for the picture at [address]. */
    protected fun song(address: String) = SongArtwork(station, address)

    protected fun hold(vararg what: String) = images.held.update { it + what }

    protected fun give(vararg what: String) = images.held.update { it - what.toSet() }

    /** Lets [frames] frames pass. */
    protected fun advance(frames: Int) {
        compose.mainClock.autoAdvance = false
        repeat(frames) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.waitForIdle()
    }

    /** The colour on each of [count] frames, or for a second, from [change] on. */
    protected fun framesOf(count: Int = 60, change: () -> Unit): List<Int> {
        compose.mainClock.autoAdvance = false
        change()
        val frames =
            List(count) {
                compose.waitForIdle()
                compose.mainClock.advanceTimeByFrame()
                colour()
            }
        return frames
    }

    /**
     * Asserts that these frames go from [from] to [to] through mixtures of the two alone, each no
     * further back than the one before, so that nothing but the two is ever seen.
     */
    protected fun List<Int>.assertFade(from: Int, to: Int) {
        assertEquals("the last frame", to, last())
        assertTrue("no fade in ${distinct().map(Integer::toHexString)}", distinct().size > 2)
        var before = 0f
        forEach { colour ->
            val share = share(colour, from, to)
            assertTrue("back from $before to $share", share >= before - 0.01f)
            before = share
        }
    }

    /** How far [colour] is from [from] to [to]; fails when it is no mixture of the two alone. */
    protected fun share(colour: Int, from: Int, to: Int): Float {
        val parts = { of: Int -> listOf(16, 8, 0).map { (of shr it and 0xFF) / 255f } }
        val start = parts(from)
        val way = parts(to).zip(start, Float::minus)
        val gone = parts(colour).zip(start, Float::minus)
        val share = gone.zip(way, Float::times).sum() / way.zip(way, Float::times).sum()
        gone.zip(way).forEach { (part, whole) ->
            assertEquals("${Integer.toHexString(colour)} is no mixture", share * whole, part, 0.02f)
        }
        return share
    }

    protected companion object {
        const val TAG = "logo"
        const val LOGO = FakeLogoStore.LOGO_COLOUR
        const val FIRST = "https://pictures.example/first.jpg"
        const val SECOND = "https://pictures.example/second.jpg"
        const val THIRD = "https://pictures.example/third.jpg"

        /** The address of a picture that cannot be had. */
        const val MISSING = "https://pictures.example/missing.jpg"
    }
}

/**
 * The player's logo with the pictures a station sends for its songs (docs/design-system.md, station
 * logos): which one shows, and that none is ever empty between two.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class PlayerLogoTest : PlayerLogoCases() {
    @get:Rule override val compose = createComposeRule()

    /** With no picture it is drawn as in a row, whether a logo or the radio icon. */
    @Test
    fun withNoPictureItIsTheStationLogoToThePixel() {
        var inARow by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalLogoLoader provides images.imageLoader) {
                val modifier = Modifier.size(100.dp).testTag(TAG)
                if (inARow) StationLogo(station, modifier) else PlayerLogo(station, null, modifier)
            }
        }

        listOf(SampleData.harbourJazz to LOGO, noLogo to noLogoColour(noLogo.id)).forEach {
            (shown, colour) ->
            inARow = false
            station = shown
            val inThePlayer = image()
            assertEquals(colour, colour())
            inARow = true
            assertTrue("$shown is not drawn as in a row", inThePlayer.sameAs(image()))
        }
    }

    @Test
    fun aPictureTakesTheLogosPlace() {
        show(FIRST)

        assertEquals(Color.RED, colour())
        // The logo is not asked for.
        assertEquals(listOf(song(FIRST)), images.asked)
    }

    @Test
    fun aPictureThatArrivesFadesInOverTheLogoWhichStaysUntilItHasLoaded() {
        hold(FIRST)
        show()

        assertEquals(setOf(LOGO), framesOf { artwork = FIRST }.toSet())
        framesOf { give(FIRST) }.assertFade(LOGO, Color.RED)
    }

    @Test
    fun theNextSongsPictureFadesInOverTheLastWhichStaysUntilItHasLoaded() {
        hold(SECOND)
        show(FIRST)

        assertEquals(setOf(Color.RED), framesOf { artwork = SECOND }.toSet())
        framesOf { give(SECOND) }.assertFade(Color.RED, Color.GREEN)
    }

    @Test
    fun theLogoComesBackOverThePictureWhenThereIsNoneAnyMore() {
        hold(station.id)
        show(FIRST)

        assertEquals(setOf(Color.RED), framesOf { artwork = null }.toSet())
        framesOf { give(station.id) }.assertFade(Color.RED, LOGO)
    }

    @Test
    fun aPictureThatCannotBeHadGivesTheLogo() {
        images.failing += MISSING
        show(FIRST)

        framesOf { artwork = MISSING }.assertFade(Color.RED, LOGO)
        assertEquals(emptySet<String>(), failed)
    }

    /** Nor does a picture that fails say that the logo did, which other rows then ask for. */
    @Test
    fun aPictureThatFailsForAStationWithNoLogoGivesTheRadioIconAndMarksNoLogoAsFailed() {
        images.failing += listOf(station.id, MISSING)
        show(FIRST)

        artwork = MISSING
        compose.waitForIdle()

        assertEquals(noLogoColour(station.id), colour())
        assertEquals(emptySet<String>(), failed)
    }

    @Test
    fun aStationWithNoLogoShowsItsSongsPictureInPlaceOfTheRadioIcon() {
        station = noLogo
        show()
        assertEquals(noLogoColour(station.id), colour())

        artwork = FIRST
        compose.waitForIdle()
        assertEquals(Color.RED, colour())

        artwork = null
        compose.waitForIdle()
        assertEquals(noLogoColour(station.id), colour())
        // It has no logo to ask for.
        assertEquals(listOf(song(FIRST)), images.asked)
    }

    /** Opened while the picture still downloads, it does not stay empty until it has. */
    @Test
    fun openedWithAPictureThatTakesLongItShowsTheLogoUntilThePictureComes() {
        hold(FIRST)
        show(FIRST)
        compose.mainClock.advanceTimeBy(1_000)

        assertEquals(LOGO, colour())
        framesOf { give(FIRST) }.assertFade(LOGO, Color.RED)
        assertEquals(listOf(song(FIRST), station), images.asked)
    }

    /**
     * The song goes while its picture still downloads, as the player opens: the wait for the
     * picture ends while the logo fades in, and the next songs' pictures show all the same.
     */
    @Test
    fun aWaitThatEndsDuringAFadeLeavesThePlayerFollowingTheSongs() {
        show()
        for (framesBefore in 0..14) {
            val opened = "https://pictures.example/opened$framesBefore.jpg"
            hold(opened)
            opening = framesBefore
            artwork = opened
            advance(framesBefore)
            artwork = null
            advance(40)
            assertEquals("the logo, after $framesBefore frames", LOGO, colour())

            artwork = SECOND
            advance(60)
            assertEquals("the next song's, after $framesBefore frames", Color.GREEN, colour())
        }
    }

    /** What is there first of all that is wanted as the player opens comes with no fade. */
    @Test
    fun aSongThatChangesAsThePlayerOpensShowsItsPictureAtOnce() {
        hold(FIRST)
        show(FIRST)

        val frames = framesOf { artwork = SECOND }

        assertEquals(Color.GREEN, frames.last())
        assertTrue("${frames.distinct()}", frames.distinct().size <= 2)
    }

    /** Opened while the logo still downloads, it shows the radio icon until it has. */
    @Test
    fun openedWithALogoThatTakesLongItShowsTheRadioIconUntilTheLogoComes() {
        station = redLogo
        hold(redLogo.id)
        show()
        advance(60)

        val icon = noLogoColour(redLogo.id)
        assertEquals(icon, colour())
        framesOf { give(redLogo.id) }.assertFade(icon, Color.RED)
    }

    /** Between two stations with no pictures: each logo is its own station's, drawn as it was. */
    @Test
    fun anotherStationsLogoFadesInOverTheLastOnceItHasLoaded() {
        station = redLogo
        show()
        assertEquals(Color.RED, colour())
        hold(greenLogo.id)

        // Loaded within the wait: nothing stands in for it.
        val waiting = framesOf(10) { station = greenLogo }
        assertEquals(setOf(Color.RED), waiting.toSet())
        framesOf { give(greenLogo.id) }.assertFade(Color.RED, Color.GREEN)
        assertEquals(listOf(redLogo, greenLogo), images.asked)
    }

    /** A switch of station answers a tap: its fade is over well before a song's. */
    @Test
    fun aSwitchOfStationFadesFasterThanASongsPicture() {
        station = redLogo
        show()
        val toAPicture = framesOf { artwork = SECOND }.indexOf(Color.GREEN)
        framesOf { artwork = null }

        val toAStation = framesOf { station = greenLogo }.indexOf(Color.GREEN)

        assertTrue("$toAStation frames, $toAPicture for a song", toAStation in 3..9)
        assertTrue("$toAStation frames, $toAPicture for a song", toAStation * 4 < toAPicture * 3)
    }

    /** A picture goes as the station that sent it, never asked for again with the next one. */
    @Test
    fun anotherStationsLogoFadesInOverThePictureOfTheLast() {
        show(FIRST)
        val before = station

        framesOf {
                station = greenLogo
                artwork = null
            }
            .assertFade(Color.RED, Color.GREEN)

        assertEquals(listOf(SongArtwork(before, FIRST), greenLogo), images.asked)
    }

    /** The radio icon is there at once, so it fades in at once. */
    @Test
    fun aStationWithNoLogoFadesInAsTheRadioIcon() {
        station = redLogo
        show()

        framesOf { station = noLogo }.assertFade(Color.RED, noLogoColour(noLogo.id))
        framesOf { station = redLogo }.assertFade(noLogoColour(noLogo.id), Color.RED)
    }

    /**
     * The last station's logo does not stay beside the next one's name while a logo downloads: the
     * next station's radio icon stands in for it, and the logo fades in over that.
     */
    @Test
    fun aLogoThatTakesLongLeavesItsPlaceToTheRadioIconUntilItComes() {
        station = redLogo
        show()
        hold(greenLogo.id)

        val icon = noLogoColour(greenLogo.id)
        framesOf { station = greenLogo }.assertFade(Color.RED, icon)
        framesOf { give(greenLogo.id) }.assertFade(icon, Color.GREEN)
    }

    /** The user gives the station another logo while it plays. */
    @Test
    fun aLogoChangedForTheSameStationFadesInOverTheOldOneHoweverLongItTakes() {
        station = redLogo
        show()
        val edited = redLogo.copy(favicon = "https://logos.example/edited.png")
        images.logos[edited.favicon] = square(Color.GREEN)
        hold(edited.id)

        assertEquals(setOf(Color.RED), framesOf { station = edited }.toSet())
        framesOf { give(edited.id) }.assertFade(Color.RED, Color.GREEN)
    }

    /** Two stations with one logo, and a saved recording of the station that plays. */
    @Test
    fun theSameLogoAgainShowsNoChange() {
        station = redLogo
        show()

        val other = redLogo.copy(id = greenLogo.id, name = "Another station")
        assertEquals(setOf(Color.RED), framesOf { station = other }.toSet())
    }

    /** Tapped through quickly: the fade begun ends, and the next is to the last station. */
    @Test
    fun throughSeveralStationsOnlyTheLastIsFadedTo() {
        station = redLogo
        show()
        val between =
            List(4) {
                val passed = redLogo.copy(id = "$it", favicon = "https://logos.example/$it.png")
                images.logos[passed.favicon] = square(if (it == 0) Color.GREEN else Color.WHITE)
                passed
            }
        compose.mainClock.autoAdvance = false

        val frames =
            (between + blueLogo).flatMap { next -> framesOf(2) { station = next } } + framesOf {}

        // Red to green, the one begun, then green to blue: none of the white ones between.
        val whole = frames.indexOf(Color.GREEN)
        assertTrue("the first fade never ends", whole > 0)
        frames.take(whole + 1).assertFade(Color.RED, Color.GREEN)
        frames.drop(whole).assertFade(Color.GREEN, Color.BLUE)
        assertTrue("two fades take ${frames.indexOf(Color.BLUE)}", Color.BLUE in frames.take(40))
    }

    @Test
    fun aSongThatGoesBeforeItsPictureHasLoadedIsNeverSeenAndItsRequestEnds() {
        hold(SECOND)
        images.pictures[THIRD] = square(Color.BLUE)
        show(FIRST)
        artwork = SECOND
        compose.waitForIdle()

        framesOf { artwork = THIRD }.assertFade(Color.RED, Color.BLUE)

        assertEquals(listOf(song(SECOND)), images.cancelled)
        assertEquals(listOf(FIRST, SECOND, THIRD).map(::song), images.asked)
    }

    /** A change in the middle of a fade waits for its end, so the artwork never jumps. */
    @Test
    fun aChangeDuringAFadeComesAfterIt() {
        hold(SECOND)
        show(FIRST)
        artwork = SECOND
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        give(SECOND)
        advance(5)
        val midway = share(colour(), Color.RED, Color.GREEN)
        assertTrue("$midway is not midway", midway > 0f && midway < 1f)

        val frames = framesOf { artwork = null }

        val whole = frames.indexOf(Color.GREEN)
        assertTrue("the fade never ends", whole > 0)
        frames.take(whole + 1).forEach { share(it, Color.RED, Color.GREEN) }
        frames.drop(whole).assertFade(Color.GREEN, LOGO)
    }

    /** The same song's picture back while the logo still fades in, as when it was lost a moment. */
    @Test
    fun aPictureThatComesBackDuringTheFadeToTheLogoFadesInAfterIt() {
        show()
        // It has faded in, not been there from the start.
        artwork = FIRST
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        artwork = null
        advance(6)
        val midway = share(colour(), Color.RED, LOGO)
        assertTrue("$midway is not midway", midway > 0f && midway < 1f)

        val frames = framesOf { artwork = FIRST }

        val whole = frames.indexOf(LOGO)
        assertTrue("the fade never ends", whole > 0)
        frames.take(whole + 1).assertFade(Color.RED, LOGO)
        frames.drop(whole).assertFade(LOGO, Color.RED)
    }

    @Test
    fun afterClearCacheThePictureIsAskedForAgain() {
        artwork = FIRST
        compose.setContent {
            val clears by images.clears.collectAsState()
            CompositionLocalProvider(
                LocalLogoLoader provides images.imageLoader,
                LocalLogoClears provides clears,
            ) {
                PlayerLogo(station, artwork, Modifier.size(100.dp).testTag(TAG))
            }
        }
        compose.waitForIdle()

        runBlocking { images.clear() }
        compose.waitForIdle()

        assertEquals(Color.RED, colour())
        assertEquals(listOf(song(FIRST), song(FIRST)), images.asked)
    }

    /** Hours of songs: each picture is asked for once, and none is asked for again. */
    @Test
    fun aHundredSongsAskForAHundredPictures() {
        show(FIRST)
        repeat(100) {
            val address = "https://pictures.example/$it.jpg"
            images.pictures[address] = square(if (it % 2 == 0) Color.GREEN else Color.RED)
            artwork = address
            compose.waitForIdle()
        }

        assertEquals(Color.RED, colour())
        assertEquals("each asked for once", 101, images.asked.size)
        assertEquals(emptyList<Any>(), images.cancelled)
    }
}

/** The same with Android's Remove animations setting on (docs/quality.md). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class PlayerLogoWithoutAnimationsTest : PlayerLogoCases() {
    @get:Rule
    override val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    /** The next picture is there at once, with no fade, and still only once it has loaded. */
    @Test
    fun aPictureIsReplacedAtOnce() {
        hold(SECOND)
        show(FIRST)

        assertEquals(setOf(Color.RED), framesOf { artwork = SECOND }.toSet())
        val frames = framesOf { give(SECOND) }
        assertEquals(Color.GREEN, frames.last())
        assertEquals(emptySet<Int>(), frames.toSet() - Color.RED - Color.GREEN)
    }

    /** So is another station's logo, and the radio icon where that takes long. */
    @Test
    fun anotherStationsLogoIsThereAtOnce() {
        station = redLogo
        show()
        val swap = framesOf { station = greenLogo }
        assertEquals(listOf(Color.RED, Color.GREEN), swap.distinct())

        hold(blueLogo.id)
        val icon = noLogoColour(blueLogo.id)
        assertEquals(listOf(Color.GREEN, icon), framesOf { station = blueLogo }.distinct())
        assertEquals(listOf(icon, Color.BLUE), framesOf { give(blueLogo.id) }.distinct())
    }
}
