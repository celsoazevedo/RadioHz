package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.serviceRole
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Each state and action of Settings › Appearance (docs/features/settings-and-menu.md). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AppearanceScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private val navigator = RecordingNavigator()

    private fun show() = compose.showSettingsPage(graph, Destination.Appearance, navigator)

    /**
     * A swatch or mode button: one choice, read as a radio button named [name], a swatch by its own
     * label, a mode button by its text.
     */
    private fun choice(name: String) =
        compose.onNode(
            (hasText(name) or hasContentDescription(name)) and
                hasClickAction() and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
        )

    private val themes =
        listOf(
            "Orange",
            "Yellow",
            "Lime",
            "Green",
            "Teal",
            "Blue",
            "Purple",
            "Pink",
            "Graphite",
        )

    private val wallpaperColours
        get() = compose.onNode(hasText("Wallpaper colours") and hasClickAction())

    @Test
    fun showsTheThemesTheModeAndPureBlack() {
        show()

        compose.onNodeWithText("Appearance").assertIsDisplayed()
        compose.onNodeWithText("Colour").assertIsDisplayed()
        themes.forEach { choice(it).assertIsDisplayed() }
        choice("Blue").assertIsSelected()
        (themes - "Blue").forEach { choice(it).assertIsNotSelected().assertIsEnabled() }
        wallpaperColours.assertIsOff()
        compose.onNodeWithText("Use your device's colours instead").assertIsDisplayed()
        compose.onNodeWithText("Mode").assertIsDisplayed()
        choice("System").assertIsSelected()
        choice("Light").assertIsNotSelected()
        choice("Dark").assertIsNotSelected()
        compose.onNode(hasText("Pure black") and hasClickAction()).assertIsOff()
        compose.onNodeWithText("Black backgrounds when dark").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(sdk = [29])
    fun wallpaperColoursAreHiddenBeforeAndroid12() = assertWallpaperColoursHidden()

    /** Android 11, the last version without wallpaper colours. */
    @Test
    @Config(sdk = [30])
    fun wallpaperColoursAreHiddenOnAndroid11() = assertWallpaperColoursHidden()

    /** Android 12, the first version with wallpaper colours. */
    @Test
    @Config(sdk = [31])
    fun wallpaperColoursAreOfferedFromAndroid12() {
        show()

        wallpaperColours.assertIsDisplayed().assertIsOff()
        themes.forEach { choice(it).assertIsEnabled() }
    }

    /**
     * Older phones: no switch, and the swatches can be chosen, with nothing else in their group.
     */
    private fun assertWallpaperColoursHidden() {
        show()

        compose.onNodeWithText("Wallpaper colours").assertDoesNotExist()
        compose.onNodeWithText("Use your device's colours instead").assertDoesNotExist()
        themes.forEach { choice(it).assertIsDisplayed().assertIsEnabled() }
        choice("Pink").performClick()
        assertEquals(Theme.Pink, graph.settings.settings.value.theme)
    }

    @Test
    fun tappingASwatchAppliesItsTheme() {
        show()

        choice("Pink").performClick()

        assertEquals(Theme.Pink, graph.settings.settings.value.theme)
        choice("Pink").assertIsSelected()
        choice("Blue").assertIsNotSelected()
    }

    /**
     * Wallpaper colours on: the swatches dim and cannot be chosen, and still show the theme kept;
     * off, they can be chosen again, and the theme kept applies.
     */
    @Test
    fun theWallpaperColoursSwitchDimsTheSwatchesAndKeepsTheTheme() {
        graph.settings.settings.value = Settings(theme = Theme.Pink)
        show()
        val shown = choice("Teal").pixels()

        wallpaperColours.performClick()

        wallpaperColours.assertIsOn()
        assertEquals(true, graph.settings.settings.value.wallpaperColours)
        themes.forEach { choice(it).assertIsNotEnabled() }
        choice("Pink").assertIsSelected()
        assertTrue(choice("Teal").pixels() != shown)
        choice("Teal").performClick()
        assertEquals(Theme.Pink, graph.settings.settings.value.theme)
        choice("Pink").assertIsSelected()
        choice("Teal").assertIsNotSelected()
        compose.assertAccessible()

        wallpaperColours.performClick()

        wallpaperColours.assertIsOff()
        assertEquals(Settings(theme = Theme.Pink), graph.settings.settings.value)
        themes.forEach { choice(it).assertIsEnabled() }
        assertEquals(shown, choice("Teal").pixels())
        choice("Teal").performClick()
        assertEquals(Theme.Teal, graph.settings.settings.value.theme)
    }

    @Test
    fun tappingAModeAppliesIt() {
        show()

        choice("Dark").performClick()

        assertEquals(Mode.Dark, graph.settings.settings.value.mode)
        choice("Dark").assertIsSelected()
        choice("System").assertIsNotSelected()
    }

    @Test
    fun thePureBlackSwitchTurnsItOnAndOff() {
        show()
        val switch = compose.onNode(hasText("Pure black") and hasClickAction())

        switch.performClick()
        switch.assertIsOn()
        assertEquals(true, graph.settings.settings.value.pureBlack)

        switch.performClick()
        switch.assertIsOff()
        assertEquals(false, graph.settings.settings.value.pureBlack)
    }

    @Test
    fun showsTheStoredChoices() {
        graph.settings.settings.value =
            Settings(
                theme = Theme.Graphite,
                wallpaperColours = true,
                mode = Mode.Light,
                pureBlack = true,
            )
        show()

        choice("Graphite").assertIsSelected().assertIsNotEnabled()
        wallpaperColours.assertIsOn()
        choice("Light").assertIsSelected()
        compose.onNode(hasText("Pure black") and hasClickAction()).assertIsOn()
    }

    @Test
    fun choicesChangedElsewhereShowAtOnce() {
        show()

        // As an imported backup changes them while the page is open.
        graph.settings.settings.value =
            Settings(
                theme = Theme.Graphite,
                wallpaperColours = true,
                mode = Mode.Dark,
                pureBlack = true,
            )
        compose.waitForIdle()

        choice("Graphite").assertIsSelected()
        choice("Blue").assertIsNotSelected().assertIsNotEnabled()
        wallpaperColours.assertIsOn()
        choice("Dark").assertIsSelected()
        compose.onNode(hasText("Pure black") and hasClickAction()).assertIsOn()
    }

    @Test
    fun backReturns() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun eachSwatchReadsOnlyItsNameAndWhetherItIsChosenInOneGroup() {
        show()

        val group = choice("Orange").fetchSemanticsNode().parent!!
        assertTrue(SemanticsProperties.SelectableGroup in group.config)
        assertEquals(themes, group.children.map { it.text() })
        themes.forEach { name ->
            val swatch = choice(name).fetchSemanticsNode()
            // The name is the swatch's own label, which a swatch whose name a scrolling edge hides
            // still has; the circle, the ring and the tick are pictures only: of what is inside
            // the swatch, a screen reader gets the name alone.
            assertEquals(
                listOf(name),
                swatch.config.getOrNull(SemanticsProperties.ContentDescription),
            )
            val read = readInside(swatch.id)
            assertEquals(name, listOf(name), read)
        }
        val info = choice("Blue").serviceInfo()
        assertTrue(info.isCheckable)
        assertTrue(info.isEnabled)
        assertEquals("Selected", info.stateDescription)
        assertEquals("Not selected", choice("Orange").serviceInfo().stateDescription)
        val collection = group.serviceInfo().collectionInfo
        assertEquals(themes.size, collection.rowCount * collection.columnCount)
    }

    /**
     * With the wallpaper colours on, each swatch still reads its name and state, as unavailable.
     */
    @Test
    fun withTheWallpaperColoursOnEachSwatchReadsAsUnavailable() {
        graph.settings.settings.value = Settings(wallpaperColours = true)
        show()

        themes.forEach { name ->
            val info = choice(name).serviceInfo()
            assertEquals(name, false, info.isEnabled)
            assertEquals(
                name,
                "android.widget.RadioButton",
                choice(name).fetchSemanticsNode().serviceRole(),
            )
        }
        assertEquals("Selected", choice("Blue").serviceInfo().stateDescription)
    }

    /** A merging node's role reaches services on a last child of its own, after its text. */
    @Test
    fun eachSwatchAndModeReachesAccessibilityServicesAsARadioButton() {
        show()

        (themes + listOf("System", "Light", "Dark")).forEach { name ->
            assertEquals(
                name,
                "android.widget.RadioButton",
                choice(name).fetchSemanticsNode().serviceRole(),
            )
        }
    }

    @Test
    fun theModesReadAsOneGroupOfRadioButtons() {
        show()

        val group = choice("System").fetchSemanticsNode().parent!!
        assertTrue(SemanticsProperties.SelectableGroup in group.config)
        assertEquals(listOf("System", "Light", "Dark"), group.children.map { it.text() })
        listOf("System", "Light", "Dark").forEach { name ->
            assertEquals(listOf(name), readInside(choice(name).fetchSemanticsNode().id))
        }
        assertEquals("Selected", choice("System").serviceInfo().stateDescription)
    }

    @Test
    fun pureBlackReadsAsOneSwitchThatSaysWhenItApplies() {
        show()

        compose
            .onNode(hasText("Pure black") and hasClickAction())
            .assert(hasText("Black backgrounds when dark"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOff()
    }

    @Test
    fun wallpaperColoursReadsAsOneSwitchThatSaysWhatItDoes() {
        show()

        wallpaperColours
            .assert(hasText("Use your device's colours instead"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOff()
    }

    @Test
    fun tabReachesEveryChoiceInOrderAndEnterOrTheCentreKeyChooses() {
        show()
        compose.useKeyboard()
        compose.onNodeWithContentDescription("Back").requestFocus()

        val reached =
            List(themes.size + 5) {
                press(Key.Tab)
                compose.focusedLabel()
            }
        // The mode and Pure black first, then Wallpaper colours and the swatches.
        assertEquals(
            listOf(
                "System",
                "Light",
                "Dark",
                "Pure black, Black backgrounds when dark",
                "Wallpaper colours, Use your device's colours instead",
            ) + themes,
            reached,
        )

        // Back to Pure black: the centre key turns it on.
        repeat(themes.size + 1) { press(Key.Tab, shift = true) }
        press(Key.DirectionCenter)
        assertEquals(true, graph.settings.settings.value.pureBlack)
        // Back to Dark, which Enter chooses.
        press(Key.Tab, shift = true)
        press(Key.Enter)
        assertEquals(Mode.Dark, graph.settings.settings.value.mode)
    }

    @Test
    fun theArrowKeysMoveAcrossAndDownTheSwatches() {
        show()
        compose.useKeyboard()
        choice("Orange").requestFocus()

        press(Key.DirectionRight)
        assertEquals("Yellow", compose.focusedLabel())
        press(Key.DirectionDown)
        assertEquals("Teal", compose.focusedLabel())
        press(Key.DirectionLeft)
        assertEquals("Green", compose.focusedLabel())
        press(Key.Enter)
        assertEquals(Theme.Green, graph.settings.settings.value.theme)
        // Up from the swatches' first row, to Wallpaper colours, over them.
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        assertEquals("Wallpaper colours, Use your device's colours instead", compose.focusedLabel())
    }

    /** With the wallpaper colours on, Tab passes over the swatches, which cannot be chosen. */
    @Test
    fun withTheWallpaperColoursOnTabPassesOverTheSwatches() {
        graph.settings.settings.value = Settings(wallpaperColours = true)
        show()
        compose.useKeyboard()
        wallpaperColours.requestFocus()

        press(Key.Tab)

        assertTrue(compose.focusedLabel() !in themes)
        press(Key.Tab, shift = true)
        assertEquals("Wallpaper colours, Use your device's colours instead", compose.focusedLabel())
    }

    @Test
    fun theFocusShows() {
        show()
        compose.useKeyboard()

        listOf(
                choice("Orange"),
                choice("Light"),
                compose.onNode(hasText("Pure black")),
                wallpaperColours,
            )
            .forEach {
                val unfocused = it.pixels()
                it.requestFocus().assertIsFocused()
                compose.waitForIdle()
                assertTrue(it.pixels() != unfocused)
            }
    }

    @Test
    fun aFailedChangeSaysItCouldNotBeMade() {
        val failing =
            object : SettingsRepository by graph.settings {
                override suspend fun update(transform: (Settings) -> Settings) = throw IOException()
            }
        compose.showComponents(player = graph.player, logos = graph.logoStore) {
            AppearanceScreen(viewModel { AppearanceViewModel(failing) }, navigator)
        }

        choice("Pink").performClick()

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        choice("Blue").assertIsSelected()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun fitsANarrowPhone() {
        show()

        checkTheWindow()
    }

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun fitsAPhoneHeldSideways() {
        show()

        checkTheWindow()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun atTheLargestTextOnANarrowPhoneThreeSwatchesStillShareARow() {
        show()

        assertEquals(listOf(3, 3, 3), swatchRows())
        checkTheWindow()
    }

    @Test
    @Config(qualifiers = "en-rXA-w411dp-h891dp-xhdpi")
    fun longNamesKeepThreeSwatchesToARowAndTheirWords() {
        show()

        assertEquals(listOf(3, 3, 3), swatchRows())
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "en-rXA-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun longNamesAtTheLargestTextOnANarrowPhoneTakeFewerSwatchesToARowAndKeepTheirWords() {
        show()

        // Three to a row at most, and fewer where the names need the room.
        val rows = swatchRows()
        assertTrue("$rows", rows.all { it <= 3 } && rows.any { it < 3 })

        checkTheWindow()
    }

    @Test
    @Config(qualifiers = "ar-rXB-w411dp-h891dp-xhdpi")
    fun rightToLeftTheSwatchesRunFromTheRight() {
        show()

        val lefts = swatchNodes().map { it.positionInRoot.x }
        // Orange first, at the right; each next one to its left, within a row.
        assertTrue(lefts[0] > lefts[1] && lefts[1] > lefts[2])
        assertTrue(lefts[3] > lefts[4] && lefts[4] > lefts[5])
        compose.assertNoTextCutOff()
        compose.assertAccessible()
    }

    /** Nothing cut off, no word broken, every target within reach, scrolled to its end. */
    private fun checkTheWindow() {
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
        compose.assertAccessible()
        compose.assertScrollsClear()
        compose.assertAccessible()
    }

    /**
     * The swatches, in the order a screen reader reads them, in any language: the last group, after
     * the mode's.
     */
    private fun swatchNodes() =
        compose
            .onAllNodes(
                hasClickAction() and
                    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
            )
            .fetchSemanticsNodes()
            .last()
            .parent!!
            .children

    /** How many swatches each row holds, from the top. */
    private fun swatchRows(): List<Int> =
        // By position, not by bounds, which are empty for a swatch below the window's edge.
        swatchNodes().groupBy { it.positionInRoot.y }.toSortedMap().values.map { it.size }

    /** What a screen reader gets from inside the merged node [id]: each text and description. */
    private fun readInside(id: Int): List<String> =
        compose
            .onAllNodes(
                SemanticsMatcher("inside node $id") { node ->
                    generateSequence(node) { it.parent }.any { it.id == id }
                },
                useUnmergedTree = true,
            )
            .fetchSemanticsNodes()
            .flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }

    /** What names the node: its own label, as a swatch's, or its text. */
    private fun SemanticsNode.text(): String =
        config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: config[SemanticsProperties.Text].joinToString { it.text }

    private fun press(key: Key, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
        }
        compose.waitForIdle()
    }
}
