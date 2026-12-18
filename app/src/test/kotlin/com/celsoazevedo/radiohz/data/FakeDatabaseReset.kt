package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.db.Rescued
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A database reset owed or not: [reset] makes one owed, with what came back, [shown] clears it and
 * counts it.
 */
class FakeDatabaseReset : DatabaseReset {
    private val state = MutableStateFlow<Rescued?>(null)

    override val owed: StateFlow<Rescued?> = state

    /** How many times [shown] was called. */
    var shownCount = 0
        private set

    /** The database was reset, with [rescued] come back. */
    fun reset(rescued: Rescued = Rescued.NOTHING) {
        state.value = rescued
    }

    override suspend fun shown() {
        shownCount++
        state.value = null
    }
}
