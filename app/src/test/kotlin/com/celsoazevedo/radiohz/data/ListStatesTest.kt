package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/features/stations.md, states: a home section and the language list each show loading, empty,
 * saved data (with "Could not update" after a failed refresh) and error, arranged through
 * [DataTestRig] as the contract tests arrange them.
 */
@RunWith(AndroidJUnit4::class)
class ListStatesTest {
    @get:Rule val rig = DataTestRig()

    @Test
    fun aSectionShowsEachState() = runTest {
        val rows = listOf(stationRow(1).toModel(), stationRow(2).toModel())
        val states =
            mapOf(
                ListKey.Genre("loading") to ListState.Loading,
                ListKey.Genre("empty") to ListState.Empty,
                ListKey.Genre("showing") to ListState.Showing(rows),
                ListKey.Genre("stale") to ListState.Showing(rows, refreshFailed = true),
                ListKey.Genre("error") to ListState.Error,
            )
        states.forEach { (list, state) -> rig.givenList(list, state) }

        states.forEach { (list, state) -> rig.stations.section(list).first { it == state } }
    }

    @Test
    fun theLanguagesShowEachStateInTurn() = runTest {
        val languages = listOf(Language("pt", "portuguese"))
        val states =
            listOf(
                ListState.Loading,
                ListState.Empty,
                ListState.Showing(languages),
                ListState.Showing(languages, refreshFailed = true),
                ListState.Error,
            )

        for (state in states) {
            rig.givenLanguages(state)
            rig.references.languages.first { it == state }
        }
    }
}
