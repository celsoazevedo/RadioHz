package com.celsoazevedo.radiohz.ui.components

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.textLayouts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Every row's first line is in one style, whatever the row does (docs/design-system.md, type). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RowTitlesTest {
    @get:Rule val compose = createComposeRule()

    private fun styleOf(text: String) = textLayouts(node(text)).single().layoutInput.style

    private fun node(text: String): SemanticsNode =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()

    @Test
    fun everyKindOfRowHasTheSameTitle() {
        compose.showComponents {
            ListRow("Row", supporting = "Second line")
            StationRow(
                SampleData.harbourJazz,
                isFavourite = false,
                onClick = {},
                onFavouriteClick = {},
            )
            ChoiceRow("Choice", selected = false, onClick = {})
            OptionRow(R.string.settings_language, "English", R.drawable.ic_language) {}
            SwitchRow("Switch", true, {}, description = "Its note")
            SwitchRow("Switch not to change", true, {}, enabled = false)
            CheckboxRow(
                "Checkbox",
                true,
                {},
                description = "Its count",
                enabled = true,
                icon = null,
            )
        }

        val title = styleOf("Row")
        listOf(
                SampleData.harbourJazz.name,
                "Choice",
                "Language",
                "Switch",
                "Switch not to change",
                "Checkbox",
            )
            .forEach { assertEquals(it, title, styleOf(it)) }
    }
}
