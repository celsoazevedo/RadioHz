package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.db.Kept
import com.celsoazevedo.radiohz.data.db.Rescued
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoredDatabaseResetTest : DatabaseResetContract() {
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "radiohz.db.reset") }

    private val stored by lazy { StoredDatabaseReset { file } }

    override val reset: DatabaseReset
        get() = stored

    override fun givenReset(rescued: Rescued) = stored.record(rescued)

    /** docs/data.md, a damaged database: a reset in one process is told in the next. */
    @Test
    fun aResetOutlivesTheProcessUntilShown() = runTest {
        stored.record(Rescued(Kept.None, Kept.Some))

        val next = StoredDatabaseReset { file }
        assertEquals(Rescued(Kept.None, Kept.Some), next.owed.first())
        next.shown()

        assertFalse(file.exists())
        assertNull(StoredDatabaseReset { file }.owed.first())
    }

    /** A file this version cannot read, as an empty one, says nothing came back. */
    @Test
    fun aFileThatCannotBeReadSaysNothingCameBack() = runTest {
        file.writeText("")

        assertEquals(Rescued.NOTHING, stored.owed.first())
    }

    /** The frame, already collecting when the database opens, hears of a reset at once. */
    @Test
    fun aResetWhileCollectedIsHeard() = runTest {
        val collecting = CompletableDeferred<Unit>()
        val heard = async {
            stored.owed.onEach { if (it == null) collecting.complete(Unit) }.first { it != null }
        }
        collecting.await()

        stored.record(Rescued.NOTHING)

        assertEquals(Rescued.NOTHING, heard.await())
    }
}
