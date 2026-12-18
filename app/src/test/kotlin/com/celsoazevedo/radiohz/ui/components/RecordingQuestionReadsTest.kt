package com.celsoazevedo.radiohz.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.ExperimentalComposeRuntimeApi
import androidx.compose.runtime.InternalComposeApi
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.remember
import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.runtime.tooling.CompositionData
import androidx.compose.runtime.tooling.CompositionObserver
import androidx.compose.runtime.tooling.IdentifiableRecomposeScope
import androidx.compose.runtime.tooling.ObservableComposition
import androidx.compose.runtime.tooling.setObserver
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The question asked before a recording ends, or starts, reads only what it needs from the player
 * while it is open (docs/architecture.md, narrow reads): whether its reason still stands. A change
 * to any other part of the player's state does not run it again. Counted, not timed.
 */
@OptIn(ExperimentalComposeRuntimeApi::class, ComposeToolingApi::class, InternalComposeApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RecordingQuestionReadsTest {
    @get:Rule val compose = createComposeRule()

    private val player = FakeRadioPlayer().apply { state.value = SampleData.recording }

    /** The composition's slot table, where each composable's name is found. */
    private var table: CompositionData? = null

    /** The composables that ran their bodies, by name, since the last [ran] was cleared. */
    private val ran = mutableListOf<String>()

    /** Notes each composable that runs, by the name its source information starts with. */
    private val observer =
        object : CompositionObserver {
            override fun onScopeEnter(scope: RecomposeScope) {
                val identity = (scope as? IdentifiableRecomposeScope)?.identity ?: return
                val group = table?.find(identity) ?: return
                // Source information starts with the composable's name: "C(Name)...".
                group.sourceInfo?.let { ran += it.substringAfter("C(").substringBefore(")") }
            }

            override fun onBeginComposition(composition: ObservableComposition) {}

            override fun onReadInScope(scope: RecomposeScope, value: Any) {}

            override fun onScopeExit(scope: RecomposeScope) {}

            override fun onEndComposition(composition: ObservableComposition) {}

            override fun onScopeInvalidated(scope: RecomposeScope, value: Any?) {}

            override fun onScopeDisposed(scope: RecomposeScope) {}
        }

    /** Shows a button labelled [label] that calls [action] on the player actions. */
    private fun show(label: String, action: (PlayerActions) -> Unit) {
        compose.setContent {
            // Keeps each composable's source information, as the layout inspector does, so that
            // it can be named.
            currentComposer.collectParameterInformation()
            val composition = currentComposer.composition
            val data = currentComposer.compositionData
            remember {
                table = data
                composition.setObserver(observer)
            }
            RadioHzTheme {
                ProvidePlayerActions(player) {
                    val actions = LocalPlayerActions.current
                    TextButton(onClick = { action(actions) }) { Text(label) }
                }
            }
        }
    }

    /**
     * A new song, the sleep timer set, and a pause: the reason stands, so the question does not run
     * again, and is still asked.
     */
    private fun assertTheQuestionDoesNotRunAgain(title: String) {
        compose.onNodeWithText(title).assertIsDisplayed()
        ran.clear()

        val other = SongState.Known(Song("Tide Tables - Slack Water", "Tide Tables", "Slack Water"))
        player.state.value = player.state.value.copy(song = other)
        compose.waitForIdle()
        player.state.value = player.state.value.copy(sleepTimerSet = true)
        compose.waitForIdle()
        player.state.value = player.state.value.copy(status = PlayerStatus.Paused)
        compose.waitForIdle()

        assertEquals(
            "Times the question ran again for parts of the player it does not use",
            0,
            ran.count { it == "RecordingQuestion" },
        )
        compose.onNodeWithText(title).assertIsDisplayed()
    }

    @Test
    fun whileOpenTheQuestionDoesNotRunAgainForPartsOfThePlayerItDoesNotUse() {
        show("Leave", PlayerActions::exit)
        compose.onNodeWithText("Leave").performClick()

        assertTheQuestionDoesNotRunAgain("Stop the recording?")
    }

    @Test
    fun whileOpenRecordsQuestionDoesNotRunAgainForPartsOfThePlayerItDoesNotUse() {
        player.state.value = SampleData.playing
        show("Record", PlayerActions::record)
        compose.onNodeWithText("Record").performClick()

        assertTheQuestionDoesNotRunAgain("Start recording?")
    }
}
