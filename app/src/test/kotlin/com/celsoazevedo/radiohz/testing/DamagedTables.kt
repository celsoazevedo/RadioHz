package com.celsoazevedo.radiohz.testing

import android.database.Cursor
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.os.CancellationSignal
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.SupportSQLiteStatement
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Opens a database whose tables a test can damage ([damage]): from then on, every statement that
 * names one fails as damage SQLite finds in a page of it does, with
 * [SQLiteDatabaseCorruptException], which an in-memory database cannot be given for real. Given to
 * Room as its open helper factory.
 */
class DamagedTables : SupportSQLiteOpenHelper.Factory {
    private val damaged = CopyOnWriteArraySet<Regex>()

    /** Damages [tables]. */
    fun damage(vararg tables: String) {
        tables.mapTo(damaged) { Regex("""\b$it\b""") }
    }

    /** Repairs every table damaged. */
    fun repair() = damaged.clear()

    private fun check(sql: String) {
        if (damaged.any { it.containsMatchIn(sql) }) {
            throw SQLiteDatabaseCorruptException("database disk image is malformed")
        }
    }

    override fun create(
        configuration: SupportSQLiteOpenHelper.Configuration,
    ): SupportSQLiteOpenHelper {
        val framework = FrameworkSQLiteOpenHelperFactory().create(configuration)
        return object : SupportSQLiteOpenHelper by framework {
            override val writableDatabase: SupportSQLiteDatabase
                get() = Checked(framework.writableDatabase)

            override val readableDatabase: SupportSQLiteDatabase
                get() = Checked(framework.readableDatabase)
        }
    }

    private inner class Checked(private val db: SupportSQLiteDatabase) :
        SupportSQLiteDatabase by db {
        override fun compileStatement(sql: String): SupportSQLiteStatement {
            check(sql)
            return db.compileStatement(sql)
        }

        override fun query(query: String): Cursor {
            check(query)
            return db.query(query)
        }

        override fun query(query: String, bindArgs: Array<out Any?>): Cursor {
            check(query)
            return db.query(query, bindArgs)
        }

        override fun query(query: SupportSQLiteQuery): Cursor {
            check(query.sql)
            return db.query(query)
        }

        override fun query(
            query: SupportSQLiteQuery,
            cancellationSignal: CancellationSignal?,
        ): Cursor {
            check(query.sql)
            return db.query(query, cancellationSignal)
        }

        override fun execSQL(sql: String) {
            check(sql)
            db.execSQL(sql)
        }

        override fun execSQL(sql: String, bindArgs: Array<out Any?>) {
            check(sql)
            db.execSQL(sql, bindArgs)
        }
    }
}
