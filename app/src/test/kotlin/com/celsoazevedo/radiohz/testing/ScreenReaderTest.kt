package com.celsoazevedo.radiohz.testing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Dialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proves that screenReaderStops() reads a screen as Compose gives it to TalkBack: a clickable row
 * as one stop with its own button after it, a label on a merged control as well as its text, no
 * hidden or cleared text, a link with its text, states and headings, rows of siblings from the
 * start side, and every window.
 */
@RunWith(AndroidJUnit4::class)
class ScreenReaderTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        MaterialTheme { Column { content() } }
    }

    @Test
    fun aClickableRowIsOneStopAndItsButtonAnother() {
        show {
            Row(Modifier.clickable(onClickLabel = "Open") {}) {
                Text("Harbour Jazz")
                Text("Bristol")
                IconButton(onClick = {}) {
                    Icon(painterResource(R.drawable.ic_share), "Share Harbour Jazz")
                }
            }
        }

        assertEquals(
            listOf("Harbour Jazz, Bristol {click: Open}", "Share Harbour Jazz [button] {click}"),
            compose.screenReaderStops(),
        )
    }

    @Test
    fun aLabelOnAMergedControlIsReadAsWellAsItsTextAndOnTheTextInsteadOfIt() {
        show {
            Button(onClick = {}, modifier = Modifier.semantics { contentDescription = "Named" }) {
                Text("Shown")
            }
            Button(onClick = {}) {
                Text("Shown", Modifier.semantics { contentDescription = "Named" })
            }
        }

        assertEquals(
            listOf("Named, Shown [button] {click}", "Named [button] {click}"),
            compose.screenReaderStops(),
        )
    }

    @Test
    fun hiddenAndClearedTextIsNotRead() {
        show {
            Text("Read")
            Box(Modifier.clearAndSetSemantics {}) { Text("Cleared") }
            Text("Hidden", Modifier.semantics { hideFromAccessibility() })
        }

        assertEquals(listOf("Read"), compose.screenReaderStops())
    }

    /**
     * A link in a text is read with the text, by its words, not as a stop of its own, as Compose
     * gives it to accessibility services: a span of the text.
     */
    @Test
    fun aLinkIsReadWithItsText() {
        show {
            Text(
                buildAnnotatedString {
                    append("Stations stay here. ")
                    withLink(LinkAnnotation.Clickable("add") {}) { append("Add them there") }
                    append(".")
                },
            )
        }

        assertEquals(
            listOf("Stations stay here. Add them there. {link: Add them there}"),
            compose.screenReaderStops(),
        )
    }

    @Test
    fun readsRolesStatesHeadingsAndLiveRegions() {
        show {
            Text("Settings", Modifier.semantics { heading() })
            Row(Modifier.toggleable(value = true, role = Role.Switch) {}) { Text("Pure black") }
            Row(Modifier.clickable {}.semantics { selected = false }) { Text("FIP") }
            Row(Modifier.clickable {}.semantics { stateDescription = "Playing now" }) {
                Text("KEXP")
            }
            Text("Connecting", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }

        assertEquals(
            listOf(
                "Settings [heading]",
                "Pure black [switch, on] {click}",
                "FIP [not selected] {click}",
                "KEXP [Playing now] {click}",
                "Connecting [live]",
            ),
            compose.screenReaderStops(),
        )
    }

    @Test
    fun readsARowFromTheStartSide() {
        val row =
            @Composable {
                Box(Modifier.fillMaxWidth()) {
                    Text("End", Modifier.align(Alignment.TopEnd))
                    Text("Start", Modifier.align(Alignment.TopStart))
                }
                Text("Under")
            }
        show {
            row()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { row() }
        }

        assertEquals(
            listOf("Start", "End", "Under", "Start", "End", "Under"),
            compose.screenReaderStops(),
        )
    }

    @Test
    fun readsEveryWindow() {
        show {
            Text("Page")
            Dialog(onDismissRequest = {}) { Text("Question") }
        }

        assertEquals(listOf("Page", "Question"), compose.screenReaderStops())
    }
}
