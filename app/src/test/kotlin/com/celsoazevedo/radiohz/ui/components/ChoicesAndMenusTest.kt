package com.celsoazevedo.radiohz.ui.components

import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.menuActions
import com.celsoazevedo.radiohz.testing.performServiceAction
import com.celsoazevedo.radiohz.testing.serviceChildren
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.serviceRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The sort line, the three-dot button and the choices as accessibility services get them, node info
 * by node info (docs/design-system.md, labels and controls; docs/quality.md, accessibility), and
 * the sort line's room for its button.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class ChoicesAndMenusTest {
    @get:Rule val compose = createComposeRule()

    /**
     * What a service reads for the merging [node]: for it and each of its children, its content
     * description, which it reads in place of the text, or else its text.
     */
    private fun words(node: SemanticsNode): List<String> =
        (listOf(node.serviceInfo()) + node.serviceChildren()).mapNotNull {
            (it.contentDescription ?: it.text)?.toString()
        }

    private fun checked(checked: Boolean) =
        if (checked) AccessibilityNodeInfo.CHECKED_STATE_TRUE
        else AccessibilityNodeInfo.CHECKED_STATE_FALSE

    private fun choice(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun menuIsOpen() = compose.onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theSortButtonSaysItsSortOnce() {
        compose.showComponents {
            SortLine(listOf("Your order", "Name"), 0, onSort = {}, count = "12 stations")
        }

        val button = compose.onNodeWithContentDescription("Sort: Your order").fetchSemanticsNode()
        assertEquals(listOf("Sort: Your order"), words(button))
        assertEquals("android.widget.Button", button.serviceRole())
    }

    @Test
    fun theSortButtonAndTheThreeDotButtonSayWhetherTheirMenuIsOpen() {
        compose.showComponents {
            MoreOptionsButton()
            SortLine(listOf("Your order", "Name"), 0, onSort = {}, count = "12 stations")
        }

        listOf("More options", "Sort: Your order").forEach { label ->
            val button = compose.onNodeWithContentDescription(label)
            // TalkBack reads a node that can expand as collapsed, and one that can collapse as
            // expanded.
            assertEquals("$label, closed", listOf(ACTION_EXPAND.id), button.menuActions())
            compose.performServiceAction(button, ACTION_EXPAND.id)
            assertTrue("$label opens its menu", menuIsOpen())
            assertEquals("$label, open", listOf(ACTION_COLLAPSE.id), button.menuActions())
            compose.performServiceAction(button, ACTION_COLLAPSE.id)
            assertTrue("$label closes its menu", !menuIsOpen())

            button.performClick()
            assertEquals(
                "$label, opened by a tap",
                listOf(ACTION_COLLAPSE.id),
                button.menuActions(),
            )
            compose.performServiceAction(button, ACTION_COLLAPSE.id)
        }
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h1000dp-xhdpi", fontScale = 2f)
    fun aLongCountLeavesTheSortButtonItsWordsWhole() {
        compose.showComponents {
            SortLine(listOf("Your order", "Name"), 0, onSort = {}, count = "5,000 stations") {
                IconButton(onClick = {}) {
                    Icon(painterResource(R.drawable.ic_grid_view), "Show as grid")
                }
            }
        }

        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    @Test
    fun choicesReachServicesAsRadioButtonsAndTheSwitchRowAsASwitch() {
        compose.showComponents {
            Button(onClick = {}) { Text("OK") }
            Column(Modifier.selectableGroup()) {
                ChoiceRow("Automatic", selected = true, onClick = {}, detail = "Portugal")
                ChoiceRow("France", selected = false, onClick = {})
            }
            ChoiceButtonGroup(listOf("System", "Light", "Dark"), 2, onSelect = {})
            SwitchRow("Pure black", true, {}, description = "Black backgrounds when dark")
        }

        // Each reaches services as Material's own button does: its text from its children, then
        // what it is from the last child, after the text.
        val ok = choice("OK").fetchSemanticsNode()
        assertEquals(listOf("OK"), words(ok))
        assertEquals("android.widget.Button", ok.serviceRole())

        mapOf("Automatic" to true, "France" to false, "Dark" to true, "Light" to false).forEach {
            (name, selected) ->
            val node = choice(name).fetchSemanticsNode()
            val info = node.serviceInfo()
            assertTrue(name, info.isCheckable)
            assertEquals(name, checked(selected), info.checked)
            assertEquals(name, if (selected) "Selected" else "Not selected", info.stateDescription)
            assertEquals(name, "android.widget.RadioButton", node.serviceRole())
        }
        assertEquals(
            listOf("Automatic", "Portugal"),
            words(choice("Automatic").fetchSemanticsNode()),
        )

        val switch = choice("Pure black").fetchSemanticsNode()
        val info = switch.serviceInfo()
        assertTrue(info.isCheckable)
        assertEquals(checked(true), info.checked)
        assertEquals("On", info.stateDescription)
        assertEquals("Switch", switch.serviceRole())
        assertEquals(listOf("Pure black", "Black backgrounds when dark"), words(switch))
    }
}
