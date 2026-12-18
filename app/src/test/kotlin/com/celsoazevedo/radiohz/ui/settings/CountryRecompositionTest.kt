package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ExperimentalComposeRuntimeApi
import androidx.compose.runtime.InternalComposeApi
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.remember
import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.runtime.tooling.CompositionData
import androidx.compose.runtime.tooling.CompositionObserver
import androidx.compose.runtime.tooling.IdentifiableRecomposeScope
import androidx.compose.runtime.tooling.LocalInspectionTables
import androidx.compose.runtime.tooling.ObservableComposition
import androidx.compose.runtime.tooling.setObserver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.countriesByName
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Country with every country the phone knows, about 250: the list is lazy and keyed by
 * country, so a search or a choice redraws only the rows that change. Counted, not timed.
 */
@OptIn(ExperimentalComposeRuntimeApi::class, ComposeToolingApi::class, InternalComposeApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class CountryRecompositionTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    /** The slot tables of the page's compositions, where each composable's name is found. */
    private val tables: MutableSet<CompositionData> = Collections.newSetFromMap(IdentityHashMap())

    /** The composables that ran their bodies, by name, since the last [ran] was cleared. */
    private val ran = mutableListOf<String>()

    /**
     * Notes each composable that runs. A composable that is skipped enters its scope but runs no
     * body, so the composables it calls do not enter theirs: a row ran when the ListRow that
     * ChoiceRow calls entered its scope.
     */
    private val observer =
        object : CompositionObserver {
            override fun onScopeEnter(scope: RecomposeScope) {
                val identity = (scope as? IdentifiableRecomposeScope)?.identity ?: return
                val group = tables.firstNotNullOfOrNull { it.find(identity) } ?: return
                // Source information starts with the composable's name: "C(ListRow)...".
                group.sourceInfo?.let { ran += it.substringAfter("C(").substringBefore(")") }
            }

            override fun onBeginComposition(composition: ObservableComposition) {}

            override fun onReadInScope(scope: RecomposeScope, value: Any) {}

            override fun onScopeExit(scope: RecomposeScope) {}

            override fun onEndComposition(composition: ObservableComposition) {}

            override fun onScopeInvalidated(scope: RecomposeScope, value: Any?) {}

            override fun onScopeDisposed(scope: RecomposeScope) {}
        }

    private fun show() {
        compose.showComponents(player = graph.player, logos = graph.logoStore) {
            // Keeps each composable's source information, as the layout inspector does, so that
            // it can be named.
            currentComposer.collectParameterInformation()
            val composition = currentComposer.composition
            remember { composition.setObserver(observer) }
            CompositionLocalProvider(LocalInspectionTables provides tables) {
                CountryScreen(
                    remember { CountryViewModel(graph.settings, graph.references) },
                    RecordingNavigator(),
                )
            }
        }
        compose.waitForIdle()
        ran.clear()
    }

    /** The rows that ran their bodies since the last check. */
    private fun rowsThatRan(): Int = ran.count { it == "ListRow" }.also { ran.clear() }

    private val rows
        get() =
            compose.onAllNodes(
                hasClickAction() and
                    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
            )

    @Test
    fun theListIsLazyAndKeyedByCountry() {
        show()

        val countries = countriesByName(graph.references.countries, Locale.UK)
        assertTrue(countries.size > 240)
        // Only the rows on screen, and those laid out ahead, are made.
        assertTrue(rows.fetchSemanticsNodes().size < 30)
        val indexOf =
            compose
                .onNode(hasScrollToIndexAction())
                .fetchSemanticsNode()
                .config[SemanticsProperties.IndexForKey]
        assertEquals(0, indexOf("automatic"))
        assertEquals(countries.indexOfFirst { it.first.code == "PT" } + 1, indexOf("PT"))
    }

    @Test
    fun typingRedrawsNoRowThatStaysOnScreen() {
        show()
        // From "a" to "an", the rows from Afghanistan to Antigua and Barbuda stay, moved up.
        compose.onNode(hasSetTextAction()).performTextInput("a")
        compose.waitForIdle()
        rowsThatRan()

        compose.onNode(hasSetTextAction()).performTextInput("n")
        compose.waitForIdle()

        assertEquals(0, rowsThatRan())
    }

    @Test
    fun choosingACountryRedrawsOnlyTheTwoRowsThatChange() {
        show()

        compose.onNode(hasText("Albania") and hasClickAction()).performClick()
        compose.waitForIdle()

        // Automatic, no longer chosen, and Albania.
        assertEquals(2, rowsThatRan())
    }
}
