package com.celsoazevedo.radiohz.wholeapp

import android.app.UiModeManager
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapTab
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.ui.components.menuAccentColour
import com.celsoazevedo.radiohz.ui.components.menuEdgeColour
import com.celsoazevedo.radiohz.ui.components.menuFill
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.colorSchemeOf
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app menu, Add a station and the snackbar through the real app, in light mode
 * (docs/features/frame-and-navigation.md, docs/features/settings-and-menu.md, add a station;
 * docs/design-system.md, which colour roles to use): the menu drawn with its fill, its edge and
 * Exit in the theme's accent for the fill, Add a station's page and its form, Back from the form to
 * the page, and a station saved ending on the page the flow began on, with its message in the
 * snackbar, which has the menus' fill and edge.
 */
@RunWith(AndroidJUnit4::class)
class AddStationFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    /** The Blue theme's light scheme, at the contrast level the phone asks for. */
    private val scheme by lazy {
        val contrast =
            if (Build.VERSION.SDK_INT >= 34) {
                ContrastLevel.of(
                    app.application.getSystemService(UiModeManager::class.java).contrast,
                )
            } else {
                ContrastLevel.Standard
            }
        colorSchemeOf(app.application, Theme.Blue, false, contrast, SchemeStyle.Light)
    }

    @Before
    fun lightMode() {
        runBlocking { app.graph.settings.update { it.copy(mode = Mode.Light) } }
    }

    private fun item(text: Int) = hasText(app.string(text)) and hasClickAction()

    private fun openMenu() {
        compose.onNode(hasContentDescription(app.string(R.string.more_options))).performClick()
        compose.waitForNode(item(R.string.menu_exit))
    }

    @Test
    fun theMenuHasItsFillItsEdgeAndExitInTheAccent() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.waitForIdle()
        val before = screen()

        openMenu()
        compose.waitForIdle()
        val after = screen()

        // The whole screen, as Android draws it: a capture of the menu's own window would show
        // the page under it. What the menu adds is its fill, its edge, and Exit in the accent
        // for the fill.
        val fill = menuFill(scheme).toArgb()
        val edge = menuEdgeColour(scheme).compositeOver(menuFill(scheme)).toArgb()
        val accent = menuAccentColour(scheme).toArgb()
        assertTrue(
            "the menu's fill, secondaryContainer",
            count(after, fill) - count(before, fill) > FILL_PIXELS,
        )
        assertTrue(
            "the menu's edge, outline at 30%",
            count(after, edge) - count(before, edge) > EDGE_PIXELS,
        )
        assertTrue(
            "Exit, the accent at its strongest for the fill",
            count(after, accent) - count(before, accent) > INK_PIXELS,
        )
    }

    /** The screen as Android shows it, every window included. */
    private fun screen(): Bitmap = app.instrumentation.uiAutomation.takeScreenshot()

    @Test
    fun addAStationOpensItsPageAndTheFormAndSavingEndsWhereItBegan() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)

        openMenu()
        compose.onNode(item(R.string.menu_add_station)).performClick()
        compose.showsPage(Destination.AddStation)
        compose.onNode(item(R.string.add_station_enter)).performClick()
        compose.showsPage(Destination.StationForm())
        app.systemBack()
        compose.showsPage(Destination.AddStation)

        compose.onNode(item(R.string.add_station_enter)).performClick()
        compose.showsPage(Destination.StationForm())
        field(R.string.station_form_name).performTextInput(NAME)
        // An address nothing answers at: the form asks, and Save anyway saves it.
        field(R.string.station_form_stream).performTextInput("http://127.0.0.1:9/live")
        compose.onNode(item(R.string.station_form_save_station)).performScrollTo().performClick()
        compose.waitForNode(item(R.string.station_form_save_anyway), millis = 20_000)
        compose.onNode(item(R.string.station_form_save_anyway)).performClick()

        compose.showsPage(Destination.Favourites)
        // The message's action: the message holds the name isolated, with marks around it.
        val action = item(R.string.station_form_open_radio_browser)
        compose.waitForNode(action)
        val snackbar =
            compose.onNode(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and
                    hasAnyDescendant(action),
            )
        val image = snackbar.captureToImage().asAndroidBitmap()
        assertTrue(
            "the snackbar's fill, secondaryContainer",
            count(image, menuFill(scheme).toArgb()) > FILL_PIXELS,
        )
        assertTrue(
            "the snackbar's edge, outline at 30%",
            count(image, menuEdgeColour(scheme).compositeOver(menuFill(scheme)).toArgb()) >
                EDGE_PIXELS,
        )
    }

    private fun field(label: Int) =
        compose.onNode(hasSetTextAction() and hasText(app.string(label)))

    /** The pixels of [image] within a small distance of [colour] in each channel. */
    private fun count(image: Bitmap, colour: Int): Int {
        var found = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val pixel = image.getPixel(x, y)
                val near =
                    listOf(16, 8, 0).all { shift ->
                        abs((pixel shr shift and 0xFF) - (colour shr shift and 0xFF)) <= NEAR
                    }
                if (near) found++
            }
        }
        return found
    }

    private companion object {
        const val NAME = "Harbour Jazz"

        /** How far apart two channels may be for a pixel to count as the colour. */
        const val NEAR = 6

        /** At least a straight side of the edge, a few hundred pixels long on any phone. */
        const val EDGE_PIXELS = 200

        /** At least a good part of a menu's or the snackbar's fill, tens of thousands of pixels. */
        const val FILL_PIXELS = 10_000

        /** At least some of the strokes of a word and its icon. */
        const val INK_PIXELS = 50
    }
}
