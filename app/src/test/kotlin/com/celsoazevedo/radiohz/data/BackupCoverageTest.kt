package com.celsoazevedo.radiohz.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Modifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.descriptors.elementNames
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * docs/data.md, coverage: every database table and column is in the backup or explicitly left out
 * of it ([BackupCoverage]). A column counts as in the backup only if a backup carries its values to
 * another phone's database: a phone with every column filled exports, an empty phone imports, and
 * each column not left out must come back with the same values.
 */
@RunWith(AndroidJUnit4::class)
class BackupCoverageTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = backgroundWorkScope()
    private val from = inMemoryDatabase()
    private val to = inMemoryDatabase()

    @After
    fun close() {
        scope.stopAndJoin()
        from.close()
        to.close()
    }

    @Test
    fun everyTableAndColumnIsInTheBackupOrLeftOutOnPurpose() = runTest {
        JsonBackupRepositoryTest.fill(from)
        val (backUp, restore) = listOf(from, to).map(::backup)
        val file = ByteArrayOutputStream().also { backUp.first.export { it } }.toByteArray()

        assertEquals(ImportResult.Imported, restore.first.import { ByteArrayInputStream(file) })

        val leftOut = BackupCoverage.leftOut.keys
        val renumbered = BackupCoverage.renumbered
        for ((table, columns) in schema(from)) {
            if (table in leftOut) continue
            val carried = columns.filter { "$table.$it" !in leftOut && "$table.$it" !in renumbered }
            // A column the backup drops comes back with its default in every row, so it shows
            // only where the rows filled differ: two values at least, NULL counted as one.
            for (column in carried) {
                val values = rows(from, "SELECT DISTINCT $column FROM $table").size
                assertTrue("$table.$column is filled with one value only", values >= 2)
            }
            val sql =
                "SELECT ${carried.joinToString()} FROM $table ORDER BY ${carried.joinToString()}"
            val rows = rows(from, sql)
            assertTrue("No $table rows to compare", rows.isNotEmpty())
            assertEquals("$table: ${carried.joinToString()}", rows, rows(to, sql))
        }
        // The renumbered links still join each track to the session it belonged to.
        val links =
            "SELECT t.text, se.started_at FROM tracks t LEFT JOIN sessions se ON se.id = t.session_id ORDER BY t.text"
        assertEquals(rows(from, links), rows(to, links))
    }

    @Test
    fun whatIsLeftOutNamesTablesAndColumnsThatExist() {
        val schema = schema(from)
        val names =
            schema.keys + schema.flatMap { (table, columns) -> columns.map { "$table.$it" } }

        assertTrue(names.containsAll(BackupCoverage.leftOut.keys + BackupCoverage.renumbered))
    }

    /** Every setting is in the backup; the player's messages are not ([pendingMessages] test). */
    @Test
    fun everySettingIsInTheBackup() = runTest {
        val (backUp, restore) = listOf(from, to).map(::backup)
        // Every setting differs from its default, so one the backup left out would show.
        Settings::class
            .java
            .declaredFields
            .filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .forEach { field ->
                field.isAccessible = true
                assertTrue(field.name, field.get(EVERY_SETTING_CHANGED) != field.get(Settings()))
            }
        backUp.second.update { EVERY_SETTING_CHANGED }
        // An import never makes Keep recordings shorter: with the shortest here, the file's comes.
        restore.second.update { it.copy(keepRecordings = KeepFor.OneMonth) }
        val file = ByteArrayOutputStream().also { backUp.first.export { it } }.toByteArray()

        restore.first.import { ByteArrayInputStream(file) }

        assertEquals(EVERY_SETTING_CHANGED, restore.second.settings.first())
    }

    /**
     * Every key of the settings store is a key of the backup's settings record ([StoredSettings]),
     * or left out of the backup on purpose ([BackupCoverage.settingsLeftOut]): those it declares,
     * and those it writes with every setting changed, a player's message pending and the debug log
     * on. So a key added to the store, a setting or not, fails here until it is put in the backup
     * or left out of it.
     */
    @Test
    fun everyKeyOfTheSettingsStoreIsInTheBackupOrLeftOutOnPurpose() = runTest {
        val expected =
            (StoredSettings.serializer().descriptor.elementNames +
                    BackupCoverage.settingsLeftOut.keys)
                .sorted()
        val declared =
            DataStoreSettingsRepository::class
                .java
                .declaredFields
                .filter {
                    Modifier.isStatic(it.modifiers) &&
                        Preferences.Key::class.java.isAssignableFrom(it.type)
                }
                .map {
                    it.isAccessible = true
                    (it.get(null) as Preferences.Key<*>).name
                }
        val store =
            PreferenceDataStoreFactory.create(scope = scope) {
                File(folder.root, "keys.preferences_pb")
            }
        val settings = DataStoreSettingsRepository(store, true) { null }
        settings.update { EVERY_SETTING_CHANGED }
        settings.updatePendingMessages { setOf("low_space") }
        settings.setDebugLog(true)

        assertEquals(expected, declared.sorted())
        assertEquals(expected, store.data.first().asMap().keys.map { it.name }.sorted())
    }

    /**
     * The debug log's switch is this device's own: a backup made with it on does not hold it, and
     * an import, which puts the file's settings in place of this device's, leaves it on.
     */
    @Test
    fun theDebugLogSwitchIsNotInTheBackup() = runTest {
        val (backUp, restore) = listOf(from, to).map(::backup)
        backUp.second.setDebugLog(true)
        restore.second.setDebugLog(true)
        val file = ByteArrayOutputStream().also { backUp.first.export { it } }.toByteArray()

        restore.first.import { ByteArrayInputStream(file) }

        assertFalse(String(file).contains("debug_log"))
        assertEquals(true, restore.second.debugLog.first())
    }

    /** The start page goes as it is: Automatic over a page chosen, and a page chosen over it. */
    @Test
    fun theStartPageIsInTheBackupAutomaticOrChosen() = runTest {
        val (backUp, restore) = listOf(from, to).map(::backup)
        for ((there, here) in
            listOf(
                StartPage.Automatic to StartPage.Stations,
                StartPage.Favourites to StartPage.Automatic,
            )) {
            backUp.second.update { it.copy(startPage = there) }
            restore.second.update { it.copy(startPage = here) }
            val file = ByteArrayOutputStream().also { backUp.first.export { it } }.toByteArray()

            restore.first.import { ByteArrayInputStream(file) }

            assertEquals(there, restore.second.settings.first().startPage)
        }
    }

    private fun backup(database: RadioHzDatabase): Pair<JsonBackupRepository, SettingsRepository> {
        val store = File(folder.root, "${System.identityHashCode(database)}.preferences_pb")
        val settings =
            DataStoreSettingsRepository(
                PreferenceDataStoreFactory.create(scope = scope) { store },
                true,
            ) {
                null
            }
        val history = RoomHistoryRepository(database, scope) { null }
        val export = File(folder.root, "export")
        val backup =
            JsonBackupRepository(
                database,
                settings,
                history::endSessionsInProgress,
                { export },
                OwnLogos({ File(folder.root, "own_logos") }),
            )
        return backup to settings
    }

    /** The app's tables and their columns. */
    private fun schema(database: RadioHzDatabase): Map<String, List<String>> {
        val db = database.openHelper.readableDatabase
        // The tables SQLite keeps the text index of the Icecast entries in are part of it.
        val tables =
            db.query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT IN " +
                        "('room_master_table', 'sqlite_sequence', 'android_metadata') " +
                        "AND name NOT LIKE 'icecast\\_search\\_%' ESCAPE '\\'",
                )
                .use { buildList { while (it.moveToNext()) add(it.getString(0)) } }
        return tables.associateWith { table ->
            db.query("PRAGMA table_info(`$table`)").use {
                buildList {
                    while (it.moveToNext()) add(it.getString(it.getColumnIndexOrThrow("name")))
                }
            }
        }
    }

    private fun rows(database: RadioHzDatabase, sql: String): List<String> =
        database.openHelper.readableDatabase.query(sql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        (0 until cursor.columnCount).joinToString("|") {
                            cursor.getString(it) ?: "null"
                        },
                    )
                }
            }
        }
}
