package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The groups of components the screenshot tests show; dialogs and menus have windows of their own.
 */
enum class Gallery(val content: @Composable () -> Unit, val ownWindow: Boolean = false) {
    Rows({ RowsGallery() }),
    Player({ PlayerGallery() }),
    Controls({ ControlsGallery() }),
    States({ StatesGallery() }),
    Dialog({ DialogGallery() }, ownWindow = true),
    ChoiceDialog({ ChoiceDialogGallery() }, ownWindow = true),
    CheckboxDialog({ CheckboxDialogGallery() }, ownWindow = true),
    Menu({ Box { MoreOptionsButton() } }, ownWindow = true),
}

/**
 * Shows [gallery] in [style], records it as `components/<gallery>_<style><suffix>.png` and checks
 * no text is cut off. The menu is opened first. ComponentAccessibilityTest runs the full
 * accessibility checks on each component alone.
 */
@OptIn(ExperimentalRoborazziApi::class)
fun ComposeContentTestRule.captureGallery(
    gallery: Gallery,
    style: SchemeStyle,
    suffix: String = "",
) {
    showComponents(style) { gallery.content() }
    if (gallery == Gallery.Menu) {
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Settings").assertExists()
    }
    val name = "components/${gallery.name.lowercase()}_${style.name.lowercase()}$suffix.png"
    if (gallery.ownWindow) captureScreenRoboImage(name) else onRoot().captureRoboImage(name)
    assertNoTextCutOff()
}

/**
 * Every component group in light, dark and pure black at the default text size, and in light right
 * to left but the menu. Times are 24-hour (en-GB).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h1300dp-mdpi")
class ComponentScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rowsLight() = compose.captureGallery(Gallery.Rows, SchemeStyle.Light)

    @Test fun rowsDark() = compose.captureGallery(Gallery.Rows, SchemeStyle.Dark)

    @Test fun rowsBlack() = compose.captureGallery(Gallery.Rows, SchemeStyle.Black)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun rowsRightToLeft() = compose.captureGallery(Gallery.Rows, SchemeStyle.Light, "_rtl")

    @Test fun playerLight() = compose.captureGallery(Gallery.Player, SchemeStyle.Light)

    @Test fun playerDark() = compose.captureGallery(Gallery.Player, SchemeStyle.Dark)

    @Test fun playerBlack() = compose.captureGallery(Gallery.Player, SchemeStyle.Black)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun playerRightToLeft() = compose.captureGallery(Gallery.Player, SchemeStyle.Light, "_rtl")

    @Test fun controlsLight() = compose.captureGallery(Gallery.Controls, SchemeStyle.Light)

    @Test fun controlsDark() = compose.captureGallery(Gallery.Controls, SchemeStyle.Dark)

    @Test fun controlsBlack() = compose.captureGallery(Gallery.Controls, SchemeStyle.Black)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun controlsRightToLeft() = compose.captureGallery(Gallery.Controls, SchemeStyle.Light, "_rtl")

    @Test fun statesLight() = compose.captureGallery(Gallery.States, SchemeStyle.Light)

    @Test fun statesDark() = compose.captureGallery(Gallery.States, SchemeStyle.Dark)

    @Test fun statesBlack() = compose.captureGallery(Gallery.States, SchemeStyle.Black)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun statesRightToLeft() = compose.captureGallery(Gallery.States, SchemeStyle.Light, "_rtl")

    @Test fun dialogLight() = compose.captureGallery(Gallery.Dialog, SchemeStyle.Light)

    @Test fun dialogDark() = compose.captureGallery(Gallery.Dialog, SchemeStyle.Dark)

    @Test fun dialogBlack() = compose.captureGallery(Gallery.Dialog, SchemeStyle.Black)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun dialogRightToLeft() = compose.captureGallery(Gallery.Dialog, SchemeStyle.Light, "_rtl")

    @Test fun choiceDialogLight() = compose.captureGallery(Gallery.ChoiceDialog, SchemeStyle.Light)

    @Test fun choiceDialogDark() = compose.captureGallery(Gallery.ChoiceDialog, SchemeStyle.Dark)

    @Test fun choiceDialogBlack() = compose.captureGallery(Gallery.ChoiceDialog, SchemeStyle.Black)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun choiceDialogRightToLeft() =
        compose.captureGallery(Gallery.ChoiceDialog, SchemeStyle.Light, "_rtl")

    @Test
    fun checkboxDialogLight() = compose.captureGallery(Gallery.CheckboxDialog, SchemeStyle.Light)

    @Test
    fun checkboxDialogDark() = compose.captureGallery(Gallery.CheckboxDialog, SchemeStyle.Dark)

    @Test
    fun checkboxDialogBlack() = compose.captureGallery(Gallery.CheckboxDialog, SchemeStyle.Black)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun checkboxDialogRightToLeft() =
        compose.captureGallery(Gallery.CheckboxDialog, SchemeStyle.Light, "_rtl")

    @Test fun menuLight() = compose.captureGallery(Gallery.Menu, SchemeStyle.Light)

    @Test fun menuDark() = compose.captureGallery(Gallery.Menu, SchemeStyle.Dark)

    @Test fun menuBlack() = compose.captureGallery(Gallery.Menu, SchemeStyle.Black)
}

/**
 * Every component group at 200% text, in light, dark and pure black: rows grow to their line
 * limits, tabs scroll and the mode buttons stack rather than break a word.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h2600dp-mdpi", fontScale = 2f)
class ComponentLargeTextScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rowsLight() = compose.captureGallery(Gallery.Rows, SchemeStyle.Light, "_200")

    @Test fun rowsDark() = compose.captureGallery(Gallery.Rows, SchemeStyle.Dark, "_200")

    @Test fun rowsBlack() = compose.captureGallery(Gallery.Rows, SchemeStyle.Black, "_200")

    @Test fun playerLight() = compose.captureGallery(Gallery.Player, SchemeStyle.Light, "_200")

    @Test fun playerDark() = compose.captureGallery(Gallery.Player, SchemeStyle.Dark, "_200")

    @Test fun playerBlack() = compose.captureGallery(Gallery.Player, SchemeStyle.Black, "_200")

    @Test fun controlsLight() = compose.captureGallery(Gallery.Controls, SchemeStyle.Light, "_200")

    @Test fun controlsDark() = compose.captureGallery(Gallery.Controls, SchemeStyle.Dark, "_200")

    @Test fun controlsBlack() = compose.captureGallery(Gallery.Controls, SchemeStyle.Black, "_200")

    @Test fun statesLight() = compose.captureGallery(Gallery.States, SchemeStyle.Light, "_200")

    @Test fun statesDark() = compose.captureGallery(Gallery.States, SchemeStyle.Dark, "_200")

    @Test fun statesBlack() = compose.captureGallery(Gallery.States, SchemeStyle.Black, "_200")

    @Test fun dialogLight() = compose.captureGallery(Gallery.Dialog, SchemeStyle.Light, "_200")

    @Test fun dialogDark() = compose.captureGallery(Gallery.Dialog, SchemeStyle.Dark, "_200")

    @Test fun dialogBlack() = compose.captureGallery(Gallery.Dialog, SchemeStyle.Black, "_200")

    @Test
    fun choiceDialogLight() =
        compose.captureGallery(Gallery.ChoiceDialog, SchemeStyle.Light, "_200")

    @Test
    fun choiceDialogDark() = compose.captureGallery(Gallery.ChoiceDialog, SchemeStyle.Dark, "_200")

    @Test
    fun choiceDialogBlack() =
        compose.captureGallery(Gallery.ChoiceDialog, SchemeStyle.Black, "_200")

    @Test
    fun checkboxDialogLight() =
        compose.captureGallery(Gallery.CheckboxDialog, SchemeStyle.Light, "_200")

    @Test
    fun checkboxDialogDark() =
        compose.captureGallery(Gallery.CheckboxDialog, SchemeStyle.Dark, "_200")

    @Test
    fun checkboxDialogBlack() =
        compose.captureGallery(Gallery.CheckboxDialog, SchemeStyle.Black, "_200")

    @Test fun menuLight() = compose.captureGallery(Gallery.Menu, SchemeStyle.Light, "_200")

    @Test fun menuDark() = compose.captureGallery(Gallery.Menu, SchemeStyle.Dark, "_200")

    @Test fun menuBlack() = compose.captureGallery(Gallery.Menu, SchemeStyle.Black, "_200")
}
