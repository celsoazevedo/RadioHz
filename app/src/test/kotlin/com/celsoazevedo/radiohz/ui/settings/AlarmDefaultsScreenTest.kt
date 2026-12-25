package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Each state and action of Settings › Alarm defaults (docs/features/settings-and-menu.md, alarm
 * defaults): the choices of an alarm's card, each a row with its value opening the shared window of
 * its choices, each choice applying at once; Vibrate, a switch; and Settings' row that opens the
 * page.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AlarmDefaultsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val navigator = RecordingNavigator()

    private fun show(style: SchemeStyle = SchemeStyle.Light) =
        compose.showSettingsPage(graph, Destination.AlarmDefaults, navigator, style = style)

    /** The row named [name], which says its value under it. */
    private fun row(name: String) = compose.onNode(hasClickAction() and hasText(name))

    /** The choice [text] in the window open, a radio button. */
    private fun choice(text: String) =
        compose.onNode(hasText(text) and isSelectable() and hasAnyAncestor(isDialog()))

    private val choices
        get() = graph.settings.settings.value.newAlarms

    @Test
    fun showsEachChoiceWithItsValue() {
        show()

        compose.onNodeWithText("Alarm defaults").assert(isHeading())
        row("Snooze").assert(hasText("5\u00A0minutes"))
        row("Snooze limit").assert(hasText("No limit"))
        row("Volume rises over").assert(hasText("30\u00A0seconds"))
        row("Play for").assert(hasText("30\u00A0minutes"))
        row("Vibrate").assertIsOff()
        compose.assertAccessible()
    }

    @Test
    fun settingsRowOpensThePage() {
        compose.showSettingsPage(graph, navigator = navigator)

        row("Alarm defaults")
            .performScrollTo()
            .assert(hasText("What new alarms start with"))
            .performClick()

        assertEquals(listOf<Any>(Destination.AlarmDefaults), navigator.calls)
    }

    /** A choice applies at once, closes the window and leaves the others as they are. */
    @Test
    fun eachChoiceIsMadeInAWindowOfItsOwn() {
        show(SchemeStyle.Dark)

        row("Snooze").performClick()
        compose.onNode(hasText("Snooze") and isHeading()).assertIsDisplayed()
        choice("5\u00A0minutes").assertIsSelected()
        compose.assertAccessible()
        choice("15\u00A0minutes").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(AlarmChoices(snoozeMinutes = 15), choices)

        row("Snooze limit").performClick()
        choice("3 times").performClick()
        row("Volume rises over").performClick()
        choice("Off").performClick()
        row("Play for").performClick()
        choice("Until stopped").performClick()
        row("Vibrate").performClick()
        compose.waitForIdle()

        assertEquals(AlarmChoices(15, snoozeLimit = 3, 0, playMinutes = null, true), choices)
        row("Play for").assert(hasText("Until stopped"))
        row("Vibrate").assertIsOn()
    }

    @Test
    fun backReturns() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }
}
