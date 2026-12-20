package com.celsoazevedo.radiohz.data

import android.content.Context
import com.celsoazevedo.radiohz.data.db.Kept
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.Rescued
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Whether the database was found damaged beyond repair, or with a schema Room cannot verify, and
 * replaced by an empty one with some of the user's data lost, until the user has been told
 * (docs/data.md, a damaged database).
 */
interface DatabaseReset {
    /** What came back of the user's data, from the reset until [shown], also in a later process. */
    val owed: Flow<Rescued?>

    /** Says the user has been told. */
    suspend fun shown()
}

/**
 * The [DatabaseReset] the app uses: a reset is kept as the file [file], in the no-backup folder,
 * which holds what came back, so that a reset in a process the playback service started is told the
 * next time the app is on screen, and no transfer carries it to another phone. The temporary file a
 * process that ended while writing it left is removed before the database next opens, with those of
 * the database's other notes (`DamagedDatabase.beforeOpen`).
 */
internal class StoredDatabaseReset(private val file: () -> File) : DatabaseReset {
    /** The app's: `no_backup/radiohz.db.reset`, found when first read, not on this thread. */
    constructor(
        context: Context,
    ) : this({ File(context.noBackupFilesDir, RadioHzDatabase.FILE_NAME + ".reset") })

    /** Counts each change to the file, so that [owed] reads it again. */
    private val changes = MutableStateFlow(0)

    override val owed: Flow<Rescued?> =
        changes.map { read() }.flowOn(Dispatchers.IO).distinctUntilChanged()

    /**
     * Called by the database, on the thread that opens it, when it was reset with [rescued] come
     * back.
     */
    fun record(rescued: Rescued) {
        try {
            writeWhole(
                file(),
                "${rescued.favourites.stored} ${rescued.history.stored}".toByteArray(),
            )
        } catch (_: IOException) {
            // Not told, on a phone too full to write the file: the database still opens.
        }
        changes.update { it + 1 }
    }

    /** What the file says came back; nothing, when it says what this version cannot read. */
    private fun read(): Rescued? {
        val parts =
            try {
                file().readText().split(' ')
            } catch (_: IOException) {
                return null
            }
        val kept = parts.map { part -> Kept.entries.firstOrNull { it.stored == part } }
        val favourites = kept.getOrNull(0)
        val history = kept.getOrNull(1)
        return if (kept.size == 2 && favourites != null && history != null) {
            Rescued(favourites, history)
        } else {
            Rescued.NOTHING
        }
    }

    override suspend fun shown() {
        withContext(Dispatchers.IO) { file().delete() }
        changes.update { it + 1 }
    }
}

/** How the reset's file stores [Kept], never by the name of a value in the code. */
private val Kept.stored: String
    get() =
        when (this) {
            Kept.All -> "all"
            Kept.Some -> "some"
            Kept.None -> "none"
        }
