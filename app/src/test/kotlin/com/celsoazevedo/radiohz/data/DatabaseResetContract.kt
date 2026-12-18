package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.db.Kept
import com.celsoazevedo.radiohz.data.db.Rescued
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What the frame relies on from a [DatabaseReset]: the KDoc of the interface and docs/data.md, a
 * damaged database. Written once, run against the fake and the real one (docs/testing.md, contract
 * tests).
 */
abstract class DatabaseResetContract {
    protected abstract val reset: DatabaseReset

    /** The database is reset, with [rescued] come back. */
    protected abstract fun givenReset(rescued: Rescued)

    @Test fun nothingIsOwedBeforeAReset() = runTest { assertNull(reset.owed.first()) }

    @Test
    fun aResetIsOwedWithWhatCameBackUntilShown() = runTest {
        val rescued = Rescued(Kept.Some, Kept.None)
        givenReset(rescued)
        assertEquals(rescued, reset.owed.first())

        reset.shown()

        assertNull(reset.owed.first())
    }

    @Test
    fun aResetAfterOneShownIsOwedAgain() = runTest {
        givenReset(Rescued.NOTHING)
        reset.shown()

        givenReset(Rescued(Kept.All, Kept.Some))

        assertEquals(Rescued(Kept.All, Kept.Some), reset.owed.first())
    }
}
