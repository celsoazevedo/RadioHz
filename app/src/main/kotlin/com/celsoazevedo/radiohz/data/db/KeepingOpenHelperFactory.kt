package com.celsoazevedo.radiohz.data.db

import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.celsoazevedo.radiohz.data.TEMPORARY
import com.celsoazevedo.radiohz.data.writeWhole
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * Opens the app's database so that damage SQLite finds in it costs the user as little as it can
 * (docs/data.md, a damaged database). Room's default handler, copied from Android's
 * `DefaultDatabaseErrorHandler`, deletes the database whenever SQLite reports it corrupt
 * (`SupportSQLiteOpenHelper.Callback.onCorruption`). This one replaces it, and deals in the same
 * way with a database Room refuses, of a schema it cannot verify or a version it has no migration
 * for, and changes nothing else about opening: it wraps the framework's helper, which calls
 * [DamagedDatabase.found] where the default handler would have run. When a database had to be
 * replaced by an empty one, what can be read of the user's data is copied back from the copy kept
 * aside ([DatabaseRescue]), which is then deleted, and [onReset] is called with what came back when
 * something did not.
 */
class KeepingOpenHelperFactory(private val onReset: (Rescued) -> Unit) :
    SupportSQLiteOpenHelper.Factory {
    override fun create(
        configuration: SupportSQLiteOpenHelper.Configuration,
    ): SupportSQLiteOpenHelper {
        val name = configuration.name ?: return FRAMEWORK.create(configuration)
        val context = configuration.context
        val damage =
            DamagedDatabase(
                { context.getDatabasePath(name) },
                { context.noBackupFilesDir },
                onReset,
            )
        // Room gives the name and the callback only (RoomConnectionManager).
        val helper =
            FRAMEWORK.create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(name)
                    .callback(KeepingCallback(configuration.callback, damage))
                    .build(),
            )
        return KeepingOpenHelper(helper, damage)
    }

    private companion object {
        val FRAMEWORK = FrameworkSQLiteOpenHelperFactory()
    }
}

/**
 * The framework's helper, which first deals with damage found earlier: before the database is
 * opened, and so before any connection to it is, [DamagedDatabase.beforeOpen] repairs it or moves
 * it aside. Damage found while it opens, as by Room's own reads on opening, is dealt with the same
 * way at once, and the open tried again, once. A database moved aside has the user's data copied
 * back from it ([DamagedDatabase.afterOpen]) before the open returns, so that nothing else, which
 * waits for the open, sees the empty one.
 */
private class KeepingOpenHelper(
    private val framework: SupportSQLiteOpenHelper,
    private val damage: DamagedDatabase,
) : SupportSQLiteOpenHelper by framework {
    /** Whether the framework's helper holds the database open. */
    private var open = false

    override val writableDatabase: SupportSQLiteDatabase
        get() = open { framework.writableDatabase }

    override val readableDatabase: SupportSQLiteDatabase
        get() = open { framework.readableDatabase }

    @Synchronized
    private fun open(database: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
        if (open) return database()
        damage.beforeOpen()
        val opened =
            try {
                database()
            } catch (e: SQLiteException) {
                if (!damage.noted) throw e
                framework.close()
                damage.beforeOpen()
                database()
            }
        open = true
        damage.afterOpen(opened)
        return opened
    }

    @Synchronized
    override fun close() {
        framework.close()
        open = false
    }
}

/** Room's callback, with [DamagedDatabase.found] in place of the default corruption handler. */
private class KeepingCallback(
    private val room: SupportSQLiteOpenHelper.Callback,
    private val damage: DamagedDatabase,
) : SupportSQLiteOpenHelper.Callback(room.version) {
    override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)

    override fun onCreate(db: SupportSQLiteDatabase) = room.onCreate(db)

    /**
     * Room refuses, with an [IllegalStateException], a database of a version it has no migration
     * for, older or newer than the app's (`RoomConnectionManager.onMigrate`, Room 2.8.5), which it
     * would otherwise have to empty: it is kept aside as one it cannot verify is ([onOpen]).
     */
    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
        refusing { room.onUpgrade(db, oldVersion, newVersion) }
    }

    override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
        refusing { room.onDowngrade(db, oldVersion, newVersion) }
    }

    /**
     * Room refuses, with an [IllegalStateException], a database whose schema it cannot verify at
     * its version: one recorded with another schema, or with no record and tables not its own
     * (`RoomConnectionManager.checkIdentity`, Room 2.8.5).
     */
    override fun onOpen(db: SupportSQLiteDatabase) = refusing { room.onOpen(db) }

    /**
     * Runs [step] of Room's open. A database Room refuses ([ROOM_REFUSALS]) no later open could
     * read, so it is noted to be moved aside, and the open fails as damage found while opening
     * does, which [KeepingOpenHelper] deals with at once. Any other failure is a mistake, and goes
     * on as it is.
     */
    private fun refusing(step: () -> Unit) =
        try {
            step()
        } catch (e: IllegalStateException) {
            if (ROOM_REFUSALS.none { e.message.orEmpty().startsWith(it) }) throw e
            damage.unusable()
            throw SQLiteException("Room cannot use the database", e)
        }

    private companion object {
        /**
         * How Room begins its refusals: a record of another schema, and tables not its own with no
         * record (`RoomConnectionManager.checkIdentity`), and a version with no migration
         * (`RoomConnectionManager.onMigrate`), in Room 2.8.5.
         */
        val ROOM_REFUSALS =
            listOf(
                "Room cannot verify the data integrity",
                "Pre-packaged database has an invalid schema",
                "A migration from",
            )
    }

    override fun onCorruption(db: SupportSQLiteDatabase) = damage.found(open = db.isOpen)
}

/**
 * What is done with the database [file] when SQLite finds it damaged (docs/data.md, a damaged
 * database). Its notes and the damaged copy it keeps until the rescue are in [folder], the
 * no-backup folder, which neither device transfer nor backup copies, so no copy or note reaches
 * another phone. [onReset] is called when the database was moved aside and replaced by an empty
 * one, with what came back of the user's data, when not all of it did.
 */
internal class DamagedDatabase(
    private val file: () -> File,
    private val folder: () -> File,
    private val onReset: (Rescued) -> Unit,
    private val now: () -> Instant = Instant::now,
) {
    /**
     * Whether a repair ran and made the database whole in this process: damage found again is not
     * repaired again. A database the check found whole was not repaired, and is checked again.
     */
    @Volatile private var repaired = false

    /**
     * Whether a damaged database was kept in this process: a later one, as the empty database that
     * replaced it damaged again, does not replace it.
     */
    @Volatile private var kept = false

    /** The note that damage was found while the database was open: what the next open does. */
    private val note: File
        get() = File(folder(), file().name + NOTE)

    /** The note that the user's data is to be copied back from the copy kept aside. */
    private val rescue: File
        get() = File(folder(), file().name + RESCUE)

    /** Whether damage found is waiting for the next open. */
    val noted: Boolean
        get() = note.exists()

    /**
     * SQLite found the database damaged. Android calls this from inside the statement that failed,
     * on its thread and perhaps inside a transaction that will be rolled back, while Room's
     * connection is open (`SQLiteStatement`, `SQLiteQuery.fillWindow`), so nothing can be repaired
     * or moved then: it is noted for the next open. Found while Android opened the file
     * (`SQLiteDatabase.open`, [open] false), the file could not be read at all: it is moved aside
     * at once, and Android then opens an empty file in its place. The move is noted first, so that
     * a process that ends part-way finishes it at the next start before the database is opened,
     * which could make an empty log beside it that would replace the log already moved.
     */
    fun found(open: Boolean) {
        if (open) return note(if (repaired) RESET else REPAIR)
        note(RESET)
        reset()
    }

    /**
     * Room cannot use the database open, whose schema it cannot verify or whose version it has no
     * migration for: no repair helps, so it is noted to be moved aside at the next open, which the
     * open that found it makes at once.
     */
    fun unusable() = note(RESET)

    /**
     * Writes the note whole, to a file of its own then renamed into place, so that a full disk or a
     * loss of power never leaves it empty or cut short.
     */
    private fun note(next: String) {
        try {
            writeWhole(note, next.toByteArray())
        } catch (_: IOException) {
            // A phone too full to write the note keeps the database as it is, and the error goes
            // on to the statement or the open that met it, not this one.
        }
    }

    /**
     * Before the database is opened: removes the temporary files of notes a process left
     * ([removeTemporaryNotes]), then checks and repairs it as a note asks, or moves it aside. Only
     * a note that says exactly so moves it aside without a check; an empty or unreadable one, as a
     * full disk or a loss of power can leave, asks for the check. A check that cannot run, for any
     * reason but damage, as a full disk, an I/O error or a file that cannot be opened at that
     * moment, moves nothing: the note stays for the next open, and the failure goes on to this one.
     */
    fun beforeOpen() {
        removeTemporaryNotes()
        val note = note
        if (!note.exists()) return
        val asked =
            try {
                note.readText()
            } catch (_: IOException) {
                REPAIR
            }
        if (asked != RESET && repair()) note.delete() else reset()
    }

    /**
     * Removes the temporary files a process that ended while writing a note left ([writeWhole]):
     * those of every note named after the database in [folder], as this one's and the reset's
     * (`DatabaseReset`). Notes are written only while the database opens or is open, so none is
     * being written before it opens.
     */
    private fun removeTemporaryNotes() {
        val prefix = file().name + "."
        folder()
            .listFiles { it.name.startsWith(prefix) && it.name.endsWith(TEMPORARY) }
            ?.forEach { it.delete() }
    }

    /**
     * Checks the database with `PRAGMA integrity_check` on a connection of its own and, when it is
     * not whole, repairs what can be rebuilt from the tables: every index, with `REINDEX`, and
     * every full-text index, the Icecast directory's, with its `rebuild` command, which `REINDEX`
     * does not touch; then checks again. A full-text index is rebuilt even when the check finds the
     * database whole: SQLite before 3.4x does not look inside one (Android 10 to 14), so damage
     * reported from it would otherwise stay. Returns whether the database is whole; only damage
     * SQLite reports makes it not, and any other failure is thrown.
     */
    private fun repair(): Boolean {
        // Damage makes the statements below throw; the handler keeps Android from deleting.
        // In write-ahead logging, as Room opens it but on a low-RAM phone: a connection opened
        // without would take the file out of that mode (Android sets the journal mode of each
        // connection it opens). On a low-RAM phone Room uses TRUNCATE, and its own open takes the
        // file back to it; one connection is open at a time, so either way nothing is lost.
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        try {
            SQLiteDatabase.openDatabase(file().path, null, flags, DatabaseErrorHandler {}).use {
                if (it.whole()) {
                    it.rebuildTextIndexes()
                    return true
                }
                it.execSQL("REINDEX")
                it.rebuildTextIndexes()
                if (!it.whole()) return false
                repaired = true
                return true
            }
        } catch (_: SQLiteDatabaseCorruptException) {
            return false
        }
    }

    /** Rebuilds every full-text index from the table it indexes. */
    private fun SQLiteDatabase.rebuildTextIndexes() {
        val indexes =
            rawQuery(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND " +
                        "sql LIKE 'CREATE VIRTUAL TABLE % USING FTS%'",
                    null,
                )
                .use { buildList { while (it.moveToNext()) add(it.getString(0)) } }
        for (index in indexes) execSQL("INSERT INTO `$index`(`$index`) VALUES ('rebuild')")
    }

    private fun SQLiteDatabase.whole(): Boolean =
        rawQuery("PRAGMA integrity_check", null).use {
            it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext()
        }

    /**
     * Moves the database aside to `<name>.corrupt` in [folder], with its `-journal` and `-wal`,
     * replacing the copy kept earlier, so that only one is ever kept; its `-shm`, which SQLite
     * builds again from the others, is deleted. The earlier copy is replaced only when there is a
     * database to keep. The main file goes last: a process that dies part-way leaves the database
     * where it was, to be dealt with at the next open, never an empty database with the damaged
     * one's log; and the files it had moved, a copy without its main file, are kept for it then. A
     * file that cannot be moved is deleted, so that an empty database can take its place. The copy
     * is kept only for the rescue, noted before the note of damage goes, so that a process ended
     * between the two still makes it; a copy with no rescue owed, which nothing would ever read, is
     * deleted, and the user told nothing came back.
     */
    private fun reset() {
        val file = file()
        File(file.path + SHM).delete()
        val keep = !kept && file.exists()
        if (keep) {
            val moved = !copy("").exists()
            copy(SHM).delete()
            for (side in SIDES) if (!moved || File(file.path + side).exists()) copy(side).delete()
            copy("").delete()
        }
        for (suffix in SIDES + "") {
            val damaged = File(file.path + suffix)
            if (damaged.exists() && !(keep && damaged.renameTo(copy(suffix)))) damaged.delete()
        }
        kept = kept || keep
        val owed = copy("").exists() && (rescue.exists() || keep && noted(rescue))
        note.delete()
        if (owed) return
        deleteCopy()
        onReset(Rescued.NOTHING)
    }

    /**
     * Once the empty database that replaced one moved aside is open as [db], before anything else
     * uses it: copies back what can be read of the user's data from the copy kept aside
     * ([DatabaseRescue]), as one transaction, and notes that the recordings the app made are to be
     * looked for (docs/playback.md, recovery and missing files). A copy that a full disk keeps from
     * being written is tried again at the next open; any other failure gives up, so that the app
     * still starts, and the user is told nothing came back. Once the copy is done, whatever came
     * back, the user is told, and then the copy and the note are deleted: nothing else reads the
     * copy. A process ended before the copy is deleted copies again at the next open, where the
     * rows copied before are left as they are; one ended after has only the note left to delete.
     */
    fun afterOpen(db: SupportSQLiteDatabase) {
        val rescue = rescue
        if (!rescue.exists()) return
        val aside = copy("")
        if (aside.exists()) {
            val rescued =
                try {
                    DatabaseRescue(aside, RecordChecks(now())).into(db)
                } catch (_: SQLiteFullException) {
                    return
                } catch (_: Exception) {
                    Rescued.NOTHING
                }
            noted(File(folder(), file().name + LOOK_FOR_RECORDINGS))
            if (!rescued.whole) onReset(rescued)
        }
        deleteCopy()
        rescue.delete()
    }

    /** The copy kept aside, `<name>.corrupt`, or the file SQLite keeps beside it with [suffix]. */
    private fun copy(suffix: String) = File(folder(), file().name + KEPT + suffix)

    /**
     * Deletes the copy kept aside, its main file last, which says the copy is there; with its
     * `-shm`, the index of its log that reading it made.
     */
    private fun deleteCopy() {
        for (suffix in SIDES + SHM + "") copy(suffix).delete()
    }

    /** Makes the empty note [file]; returns whether it is there. */
    private fun noted(file: File): Boolean =
        try {
            file.createNewFile()
            true
        } catch (_: IOException) {
            false
        }

    internal companion object {
        /** The note's name after the database's. */
        const val NOTE = ".damaged"

        /** The kept copy's name after the database's. */
        const val KEPT = ".corrupt"

        /** The name, after the database's, of the note that the rescue is owed. */
        const val RESCUE = ".rescue"

        /**
         * The name, after the database's, of the note that the recordings the app made are to be
         * looked for, since the index was replaced.
         */
        const val LOOK_FOR_RECORDINGS = ".recordings"

        /** What the note says the next open does. */
        private const val REPAIR = "repair"
        private const val RESET = "reset"

        /** The files SQLite keeps beside the database, moved before it. */
        private val SIDES = listOf("-journal", "-wal")

        /** The shared-memory index of the write-ahead log, which SQLite builds again. */
        private const val SHM = "-shm"
    }
}
