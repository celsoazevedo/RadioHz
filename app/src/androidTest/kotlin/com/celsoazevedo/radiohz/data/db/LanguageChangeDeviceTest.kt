package com.celsoazevedo.radiohz.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The database written in one language stays whole when the app opens it in another, as after a
 * change of the phone's language or the app's own (docs/data.md, schema). Android's UNICODE and
 * LOCALIZED collations compare by the locale the connection was opened with, so an index stored in
 * one of them is out of order in another language, SQLite reports the database corrupt, and the
 * default error handler deletes the file. Only a device shows it: under Robolectric this test
 * passes even with such an index.
 */
@RunWith(AndroidJUnit4::class)
class LanguageChangeDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val defaultLocale = Locale.getDefault()

    @After
    fun restore() {
        Locale.setDefault(defaultLocale)
        context.deleteDatabase(FILE_NAME)
    }

    @Test
    fun theDatabaseStaysWholeAfterTheLanguageChanges() = runBlocking {
        context.deleteDatabase(FILE_NAME)
        Locale.setDefault(Locale.forLanguageTag("en-GB"))
        open().run {
            stationDao().upsert(NAMES.mapIndexed { i, name -> station("s$i", name) })
            favouriteDao().insert(FavouriteEntity("s0", 0, Instant.EPOCH, null))
            close()
        }

        // Japanese sorts Kana and Han before Greek, Cyrillic, Hangul and Arabic; English does not.
        Locale.setDefault(Locale.forLanguageTag("ja-JP"))
        open().run {
            assertEquals(listOf("ok"), integrityCheck())
            stationDao().deleteUnusedStations(null, null)
            stationDao().upsert(NAMES.mapIndexed { i, name -> station("s$i", "$name 2") }.take(1))

            assertEquals(listOf("ok"), integrityCheck())
            assertEquals(listOf("s0"), favouriteDao().idsInYourOrder())
            close()
        }
    }

    private fun open(): RadioHzDatabase =
        Room.databaseBuilder(context, RadioHzDatabase::class.java, FILE_NAME).build()

    /**
     * SQLite's integrity check, in a transaction of its own on the connection that writes. Outside
     * one, Android runs it on another of the database's connections, where now and then, after
     * large writes, it found the database locked and reported it in its result.
     */
    private fun RadioHzDatabase.integrityCheck(): List<String> =
        runInTransaction<List<String>> {
            buildList {
                openHelper.writableDatabase.query("PRAGMA integrity_check").use {
                    while (it.moveToNext()) add(it.getString(0))
                }
            }
        }

    private fun station(id: String, name: String) =
        StationEntity(id, name, "", "", "", "", "", "", "", "", 0, false)

    private companion object {
        const val FILE_NAME = "language-change-test.db"

        /** Names in several scripts, each many times, so the name index spans several pages. */
        val NAMES =
            (1..40).flatMap { n ->
                listOf(
                    "Radio $n",
                    "Ράδιο $n",
                    "Радио $n",
                    "ラジオ $n",
                    "らじお $n",
                    "電台 $n",
                    "라디오 $n",
                    "راديو $n",
                    "רדיו $n",
                )
            }
    }
}
