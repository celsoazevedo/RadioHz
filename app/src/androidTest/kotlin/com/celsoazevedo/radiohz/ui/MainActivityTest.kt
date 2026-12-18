package com.celsoazevedo.radiohz.ui

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a device or emulator. Compose's built-in accessibility checks need API 34 or later and
 * work only here; under Robolectric they do nothing.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    /**
     * The real activity starts on its first page, Stations, headed with its title, and from API 34
     * the screen passes Compose's accessibility checks, which earlier versions do not have; there
     * the test checks the first page only. The page asks the test's local directory for its lists,
     * which it does not have, so the checks see the page as it is with nothing to show.
     */
    @Test
    fun opensOnTheFirstPageAndPassesAccessibilityChecksFromApi34() =
        runAndroidComposeUiTest(MainActivity::class.java) {
            val page = Destination.Stations.toString()
            val title = checkNotNull(activity).getString(R.string.tab_stations)

            // The frame draws once the settings are read, off the main thread.
            waitUntil(timeoutMillis = 10_000) {
                onAllNodes(hasTestTag(page)).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag(page).assertIsDisplayed()
            onNode(hasText(title) and isHeading() and hasAnyAncestor(hasTestTag(page)))
                .assertIsDisplayed()

            if (Build.VERSION.SDK_INT >= 34) {
                enableAccessibilityChecks()
                onRoot().tryPerformAccessibilityChecks()
            }
        }

    /** Proves the checks above run: an unlabelled 10 dp clickable must fail them. */
    @Test
    fun accessibilityChecksCatchAProblem() {
        assumeTrue("Compose's accessibility checks need API 34", Build.VERSION.SDK_INT >= 34)
        runAndroidComposeUiTest(ComponentActivity::class.java) {
            setContent { Box(Modifier.size(10.dp).clickable {}) }
            enableAccessibilityChecks()

            assertThrows(Throwable::class.java) { onRoot().tryPerformAccessibilityChecks() }
        }
    }
}
