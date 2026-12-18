package com.celsoazevedo.radiohz.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.rules.SourceTree
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The user's data survives every change of the schema (docs/architecture.md, schema changes): each
 * version keeps its exported schema in app/schemas, each step from a version to the next has its
 * migration, and a database created from each earlier version's schema opens through the app's own
 * open at the newest, migrated, not kept aside. A migration's own test, that it keeps every row,
 * goes here too: a database made with [createVersion] and filled at the earlier version, then
 * opened with [RadioHzDatabase.build].
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val told = mutableListOf<Rescued>()

    /** The database's version, as Room creates it. */
    private val version =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build().run {
            openHelper.writableDatabase.version.also { close() }
        }

    @Before
    @After
    fun delete() {
        context.deleteDatabase(FILE_NAME)
        context.noBackupFilesDir
            .listFiles { it.name.startsWith(FILE_NAME) }
            ?.forEach { it.delete() }
    }

    /** Every version from 1 keeps its schema file, and there is no other. */
    @Test
    fun everyVersionKeepsItsSchema() {
        assertEquals(
            (1..version).map { "$it.json" }.toSet(),
            SCHEMAS.list()!!.toSet(),
        )
    }

    /** One migration for each step from a version to the next, and no other. */
    @Test
    fun everyStepHasItsMigration() {
        assertEquals(
            (1 until version).map { it to it + 1 },
            RadioHzDatabase.MIGRATIONS.map { it.startVersion to it.endVersion },
        )
    }

    /**
     * A database of each version, created from its exported schema, opens through the app's own
     * open at the newest version, as Room expects it, and is not kept aside: the newest opens as it
     * is, and each earlier one is migrated.
     */
    @Test
    fun aDatabaseOfEachVersionOpensAtTheNewest() = runTest {
        for (from in 1..version) {
            delete()
            createVersion(from)

            RadioHzDatabase.build(context, { told += it }, FILE_NAME).run {
                assertEquals("From $from", version, openHelper.writableDatabase.version)
                close()
            }

            assertEquals("From $from", emptyList<Rescued>(), told)
            assertFalse(
                "From $from: kept aside",
                File(context.noBackupFilesDir, "$FILE_NAME.corrupt").exists(),
            )
        }
    }

    /**
     * Creates the database file of [version] from its exported schema, as Room would have created
     * it at that version: its tables, indexes, text index triggers and Room's record of the schema.
     */
    private fun createVersion(version: Int) {
        val schema =
            Json.parseToJsonElement(File(SCHEMAS, "$version.json").readText())
                .jsonObject["database"]!!
                .jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(FILE_NAME), null).use { db ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity["tableName"]!!.jsonPrimitive.content
                val statements =
                    listOf(entity["createSql"]!!) +
                        entity.list("indices").map { it.jsonObject["createSql"]!! } +
                        entity.list("contentSyncTriggers")
                for (sql in statements) {
                    db.execSQL(sql.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            for (sql in schema["setupQueries"]!!.jsonArray) db.execSQL(sql.jsonPrimitive.content)
            db.version = version
        }
    }

    private fun JsonObject.list(name: String) = this[name]?.jsonArray.orEmpty()

    private companion object {
        const val FILE_NAME = "migration-test.db"

        val SCHEMAS = File(SourceTree.root, "app/schemas/${RadioHzDatabase::class.java.name}")
    }
}
