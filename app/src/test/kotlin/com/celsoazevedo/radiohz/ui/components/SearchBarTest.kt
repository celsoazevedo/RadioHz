package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The search bar (docs/design-system.md, controls), as Stations and Settings › Country use it. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SearchBarTest {
    @get:Rule val compose = createComposeRule()

    private val state = TextFieldState()

    private val calls = mutableListOf<String>()

    private fun show(trailing: Boolean = false) = compose.showComponents {
        SearchBar(
            state,
            "Search things",
            trailing =
                if (trailing) {
                    {
                        IconButton(onClick = { calls += "filters" }) {
                            Icon(painterResource(R.drawable.ic_tune), "Filters")
                        }
                    }
                } else {
                    null
                },
        )
    }

    private val bar
        get() = compose.onNode(hasSetTextAction())

    /** Named by its placeholder, empty or not, and the placeholder is not read as well. */
    @Test
    fun readsItsPlaceholderOnceAsItsNameWithOrWithoutText() {
        show()

        bar.assert(hasContentDescription("Search things"))
        assertEquals(1, compose.screenReaderStops().count { "Search things" in it })
        compose.assertAccessible()

        bar.performTextInput("jazz")

        bar.assert(hasContentDescription("Search things") and hasText("jazz"))
        assertEquals(1, compose.screenReaderStops().count { "Search things" in it })
    }

    @Test
    fun clearSearchComesWithTextAndEmptiesTheBarWhichKeepsTheFocus() {
        show()
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()

        bar.performTextInput("jazz")
        compose.onNodeWithContentDescription("Clear search").performClick()

        bar.assert(hasText("")).assertIsFocused()
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    /** The trailing action, as Stations' filter button, comes after Clear search, at the end. */
    @Test
    fun theTrailingActionComesAfterClearSearch() {
        show(trailing = true)
        bar.performTextInput("jazz")

        val stops = compose.screenReaderStops()
        val field = stops.indexOfFirst { "Search things" in it }
        assertTrue(stops.toString(), stops[field + 1].startsWith("Clear search"))
        assertTrue(stops.toString(), stops[field + 2].startsWith("Filters"))
        compose.onNodeWithContentDescription("Filters").performClick()
        assertEquals(listOf("filters"), calls)
        compose.assertAccessible()
    }
}
