package com.celsoazevedo.radiohz.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.JsonBackupRepositoryTest.Companion.T0
import com.celsoazevedo.radiohz.data.JsonBackupRepositoryTest.Companion.fill
import com.celsoazevedo.radiohz.data.JsonBackupRepositoryTest.Companion.snapshot
import com.celsoazevedo.radiohz.data.api.assertStoredStationIsChecked
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.db.LanguageEntity
import com.celsoazevedo.radiohz.data.db.ListEntity
import com.celsoazevedo.radiohz.data.db.ListEntryEntity
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.db.ServerEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.LogoEntity
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddress
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Duration
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * A backup file written by someone else (docs/data.md, backup; docs/quality.md, untrusted data):
 * every file either changes nothing, or imports only records that passed the same checks as data
 * from the network, and an export holds what the documents list and nothing else.
 */
@RunWith(AndroidJUnit4::class)
class HostileBackupTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = backgroundWorkScope()
    private val database = inMemoryDatabase()
    private val history = RoomHistoryRepository(database, scope) { null }
    private val settings by lazy {
        DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) {
                File(folder.root, "settings.preferences_pb")
            },
            wallpaperAvailable = true,
        ) {
            null
        }
    }
    private val backup by lazy {
        JsonBackupRepository(
            database,
            settings,
            history::endSessionsInProgress,
            { File(folder.root, "export") },
            OwnLogos({ File(folder.root, "own_logos") }),
        ) {
            T0
        }
    }

    @After
    fun close() {
        scope.stopAndJoin()
        database.close()
    }

    // All or nothing.

    /**
     * One transaction: whatever stops the import at the file's last record, favourites, history,
     * stations and settings are left exactly as they were.
     */
    @Test
    fun aFailureAtTheLastRecordLeavesEverythingAsItWas() = runTest {
        val before = arrange()
        val whole = export()
        val last = whole.lastIndexOf(",\n{")
        val start = whole.substring(0, last + 2)
        val failing =
            mapOf(
                "a read that fails" to FailingStream(start.toByteArray()),
                "a second header" to text("$start{\"type\":\"radiohz_backup\",\"version\":1}\n]"),
                "an unknown type" to text("$start{\"type\":\"recording\",\"uri\":\"x\"}\n]"),
                "a missing field" to text("$start{\"type\":\"track\",\"played_at\":1}\n]"),
                "a wrong type" to text("$start{\"type\":\"track\",\"station_id\":1}\n]"),
                "no end" to text("$start{\"type\":\"track\""),
                "a record over its cap" to
                    text("$start{\"type\":\"track\",\"text\":\"${"x".repeat(300_000)}\"}]"),
            )

        for ((name, file) in failing) {
            val result = backup.import { file }

            assertTrue("$name: $result", result != ImportResult.Imported)
            assertUnchanged(name, before)
        }
    }

    /** A file that cannot be read to its end could not be opened; it is not called damaged. */
    @Test
    fun aReadThatFailsPartWayIsUnreadable() = runTest {
        val whole = export()
        val start = whole.substring(0, whole.lastIndexOf(",\n{") + 2)

        assertEquals(ImportResult.Unreadable, backup.import { FailingStream(start.toByteArray()) })
    }

    // Duplicates and references.

    /** As with a station or a favourite given twice, the first session record with an ID wins. */
    @Test
    fun recordsGivenTwiceAreImportedOnce() = runTest {
        val file =
            file(
                station(1, name = "First"),
                station(1, name = "Second"),
                favourite(1, position = 0),
                favourite(1, position = 1),
                session(id = 7, startedAt = 0, lastHeardAt = 60_000),
                session(id = 7, startedAt = 120_000, lastHeardAt = 180_000),
                track(sessionId = 7, playedAt = 30_000, text = "Song"),
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals("First", single("SELECT name FROM stations"))
        assertEquals(1, count("favourites"))
        assertEquals(listOf("0|60000|60000"), rows(SESSION_TIMES))
        assertEquals(
            listOf("0"),
            rows("SELECT s.started_at FROM tracks t JOIN sessions s ON s.id = t.session_id"),
        )
    }

    @Test
    fun recordsThatReferToNothingImportedAreRefusedAlone() = runTest {
        val file =
            file(
                favourite(1, position = 0),
                session(id = 1, startedAt = 0, lastHeardAt = 60_000),
                track(sessionId = 1, playedAt = 1_000, text = "Before its station"),
                station(1),
                track(sessionId = 1, playedAt = 2_000, text = "Its session was refused"),
                track(sessionId = 2, playedAt = 3_000, text = "Its session comes later"),
                session(id = 2, startedAt = 0, lastHeardAt = 60_000),
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(0, count("favourites"))
        assertEquals(1, count("sessions"))
        assertEquals(2, count("tracks"))
        assertEquals(0, count("tracks WHERE session_id IS NOT NULL"))
    }

    /**
     * A track keeps the session it names only when it is of that session's station; otherwise it is
     * kept without a session. Its time does not decide, since the player's own tracks can be dated
     * outside their session (docs/data.md, history and import).
     */
    @Test
    fun aTrackKeepsItsSessionOnlyOfItsStationWhateverItsTime() = runTest {
        val file =
            file(
                station(1),
                station(2),
                """{"type":"session","id":1,"station_id":"${testStationId(1)}","started_at":10000,"ended_at":60000,"last_heard_at":90000,"sent_song_info":true}""",
                track(sessionId = 1, playedAt = 10_000, text = "At its start"),
                track(sessionId = 1, playedAt = 90_000, text = "At its last-heard time"),
                track(sessionId = 1, playedAt = 9_999, text = "Before it"),
                track(sessionId = 1, playedAt = 90_001, text = "After it"),
                """{"type":"track","station_id":"${testStationId(2)}","session_id":1,"played_at":30000,"text":"Another station"}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(
            listOf(
                "After it|10000",
                "Another station|null",
                "At its last-heard time|10000",
                "At its start|10000",
                "Before it|10000",
            ),
            rows(
                "SELECT t.text || '|' || ifnull(s.started_at, 'null') FROM tracks t " +
                    "LEFT JOIN sessions s ON s.id = t.session_id ORDER BY t.text",
            ),
        )
    }

    /**
     * A station record that nothing imported refers to is not kept, even when a record that would
     * have referred to it was refused alone; a station the phone already had keeps its row.
     */
    @Test
    fun stationsNothingImportedRefersToAreNotKept() = runTest {
        database.stationDao().upsert(listOf(stationRow(6), stationRow(8)))
        val far = (T0 + Duration.ofDays(2)).toEpochMilli()
        val file =
            file(
                station(1),
                station(2),
                station(3),
                station(4),
                station(5),
                station(6),
                station(7),
                station(8),
                favourite(1, position = 0),
                favourite(4, position = 1, addedAt = far),
                // Ends before it starts: refused alone.
                """{"type":"session","id":1,"station_id":"${testStationId(3)}","started_at":60000,"ended_at":0,"last_heard_at":60000,"sent_song_info":false}""",
                // In progress and under 30 seconds: dropped as at start-up.
                """{"type":"session","id":2,"station_id":"${testStationId(5)}","started_at":0,"last_heard_at":1000,"sent_song_info":false}""",
                """{"type":"track","station_id":"${testStationId(7)}","played_at":1,"text":"Song"}""",
                """{"type":"track","station_id":"${testStationId(8)}","played_at":1,"text":""}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(
            listOf(1, 6, 7, 8).map(::testStationId),
            rows("SELECT id FROM stations ORDER BY id"),
        )
    }

    // Station IDs and addresses.

    /**
     * A station the user added has a random UUID (version 4, variant 1), as the app gives one. A
     * station called the user's with an ID of another form, which could be radio-browser's older
     * kind or an Icecast copy's, is refused alone, and so is what refers to it.
     */
    @Test
    fun aStationTheUserAddedWithAnIdOfAnotherFormIsRefused() = runTest {
        val timeBased = "960e57c5-0601-11e8-ae97-52543be04c81"
        val nameBased = "4d4c6b8e-8fd3-3b6f-9f4c-1a8f0a2c7e55"
        val otherVariant = "d1a54d2e-623e-4970-cb11-35f7b56c5ec3"
        val random = "d1a54d2e-623e-4970-ab11-35f7b56c5ec3"
        val ids = listOf(timeBased, nameBased, otherVariant, random)
        val records =
            ids.map {
                """{"type":"station","station":{"stationuuid":"$it","name":"Mine","url":"https://stream.example/$it"},"source":"own"}"""
            } +
                ids.mapIndexed { i, it ->
                    """{"type":"favourite","station_id":"$it","position":$i,"added_at":1}"""
                }

        assertEquals(
            ImportResult.Imported,
            backup.import { fileOfVersion(2, *records.toTypedArray()) },
        )

        assertEquals(listOf(random), rows("SELECT id FROM stations"))
        assertEquals(listOf(random), rows("SELECT station_id FROM favourites"))
    }

    @Test
    fun idsThatAreNotStationIdsAreRefusedWherever() = runTest {
        val id = "d1a54d2e-623e-4970-ab11-35f7b56c5ec3"
        val bad =
            listOf(
                id.uppercase(),
                id + "0",
                id.drop(1),
                " " + id,
                id.replace('-', '_'),
                "'; DROP TABLE favourites; --",
                "00000000-0000-4000-8000-00000000001' OR '1'='1",
                "../../../data/data/com.celsoazevedo.radiohz",
                "%2e%2e%2fjson%2fvote",
                "",
                "g".repeat(8) + id.drop(8),
                "٠".repeat(8) + id.drop(8),
                "x".repeat(200_000),
            )
        val records =
            listOf(station(2), favourite(2, position = 0)) +
                bad.flatMap { raw ->
                    val quoted = Json.encodeToString(String.serializer(), raw)
                    listOf(
                        """{"type":"station","station":{"stationuuid":$quoted,"url":"https://a.example/"}}""",
                        """{"type":"favourite","station_id":$quoted,"position":1,"added_at":1}""",
                        """{"type":"session","id":1,"station_id":$quoted,"started_at":0,"last_heard_at":60000,"sent_song_info":false}""",
                        """{"type":"track","station_id":$quoted,"played_at":1,"text":"Song"}""",
                    )
                }

        assertEquals(ImportResult.Imported, backup.import { file(*records.toTypedArray()) })

        assertEquals(listOf(testStationId(2)), rows("SELECT id FROM stations"))
        assertEquals(listOf(testStationId(2)), rows("SELECT station_id FROM favourites"))
        assertEquals(0, count("sessions"))
        assertEquals(0, count("tracks"))
    }

    /**
     * An address that is not `http` or `https` is dropped, and a station left with no stream is
     * refused. Addresses of hosts that may not be contacted (loopback, numbers in other spellings)
     * are stored in their canonical form, as from the directory: the address rule refuses them when
     * they are used (docs/data.md, untidy data).
     */
    @Test
    fun hostileAddressesAreDroppedOrStoredToBeCheckedWhenUsed() = runTest {
        val refused =
            listOf(
                "file:///data/data/com.celsoazevedo.radiohz/databases/radiohz.db",
                "content://media/external/audio/media/1",
                "javascript:alert(1)",
                "data:audio/mpeg;base64,AAAA",
                "ftp://a.example/live",
                "http://",
                "//a.example/live",
                "https://a.example/" + "x".repeat(2_000),
            )
        val stored =
            listOf("http://127.0.0.1:8000/live", "http://[::1]/live", "http://2130706433/live")
        val records =
            (refused + stored).mapIndexed { i, url ->
                val quoted = Json.encodeToString(String.serializer(), url)
                """{"type":"station","station":{"stationuuid":"${testStationId(i + 1)}","url":$quoted,"url_resolved":$quoted,"homepage":$quoted,"favicon":$quoted}}"""
            } + (refused + stored).indices.map { favourite(it + 1, position = it) }

        assertEquals(ImportResult.Imported, backup.import { file(*records.toTypedArray()) })

        val stations = storedStations()
        assertEquals(stored, stations.map { it.url })
        stations.forEach(::assertStoredStationIsChecked)
    }

    // Times.

    /**
     * A time more than a day after the import, or before the epoch, cannot be right and is refused
     * alone (docs/data.md, import). The epoch itself is kept: a phone whose clock was reset may
     * give it.
     */
    @Test
    fun timesInTheFarFutureOrBeforeTheEpochAreRefusedAlone() = runTest {
        val year9999 = Instant.parse("9999-12-31T23:59:59Z").toEpochMilli()
        val file =
            file(
                station(1),
                station(2),
                station(3),
                station(4),
                station(5),
                favourite(1, position = 0, addedAt = Long.MAX_VALUE),
                favourite(2, position = 1, addedAt = year9999),
                favourite(3, position = 2, addedAt = Long.MIN_VALUE),
                favourite(4, position = 3, addedAt = -1),
                favourite(5, position = 4, addedAt = 0),
                session(id = 1, startedAt = Long.MIN_VALUE, lastHeardAt = Long.MAX_VALUE),
                session(id = 2, startedAt = year9999, lastHeardAt = year9999),
                session(id = 3, startedAt = Long.MIN_VALUE, lastHeardAt = -1),
                session(id = 4, startedAt = -1, lastHeardAt = 60_000),
                session(id = 5, startedAt = 0, lastHeardAt = 60_000),
                track(sessionId = 5, playedAt = Long.MIN_VALUE, text = "Long past"),
                track(sessionId = 5, playedAt = -1, text = "Before the epoch"),
                track(sessionId = 5, playedAt = Long.MAX_VALUE, text = "Far future"),
                track(sessionId = 5, playedAt = 0, text = "The epoch"),
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(listOf(testStationId(5)), rows("SELECT station_id FROM favourites"))
        assertEquals(listOf("0|60000|60000"), rows(SESSION_TIMES))
        assertEquals(listOf("The epoch"), rows("SELECT text FROM tracks"))
    }

    // Settings.

    /** Every hostile value of a setting gives its default; a key the file should not hold, none. */
    @Test
    fun hostileSettingValuesGiveTheirDefaults() = runTest {
        settings.update { Settings(theme = Theme.Orange, mode = Mode.Dark) }
        val file =
            file(
                """{"type":"settings","settings":{"theme":"WALLPAPER","mode":"Dark","country":"ZZ",""" +
                    """"favourites_sort":"name ","favourites_view":"${"x".repeat(200_000)}",""" +
                    """"recording_format":"never","converted_format":"OPUS",""" +
                    """"recording_place":"cloud","recording_folder":"file:///sdcard/Music",""" +
                    """"opus_bitrate":-1,"aac_bitrate":2147483647,"recording_limit":"6h",""" +
                    """"pending_messages":["low_space"]}}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(Settings(), settings.settings.first())
        assertEquals(emptySet<String>(), settings.pendingMessages.first())
    }

    /** A theme that is not one of the app's, such as "amber", gives the default, Blue. */
    @Test
    fun aThemeThatIsNotOneOfTheAppsGivesTheDefault() = runTest {
        settings.update { Settings(theme = Theme.Orange) }
        val file = file("""{"type":"settings","settings":{"theme":"amber","pure_black":true}}""")

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(Settings(theme = Theme.Blue, pureBlack = true), settings.settings.first())
    }

    @Test
    fun aCountryInAnyCaseIsTakenAndOneThePhoneDoesNotKnowIsAutomatic() = runTest {
        for ((sent, expected) in
            listOf(
                "gb" to CountryChoice.Chosen(Country("GB")),
                " PT " to CountryChoice.Chosen(Country("PT")),
                "GBR" to CountryChoice.Automatic,
                "../" to CountryChoice.Automatic,
                "" to CountryChoice.Automatic,
            )) {
            val file = file("""{"type":"settings","settings":{"country":"$sent"}}""")

            assertEquals(sent, ImportResult.Imported, backup.import { file })
            assertEquals(sent, expected, settings.settings.first().country)
        }
    }

    /**
     * A recording folder longer than an address may be is no folder, as one that is not the
     * storage's own; one of 2,000 characters is kept (docs/settings.md, storage keys).
     */
    @Test
    fun aRecordingFolderLongerThanAnAddressIsNoFolder() = runTest {
        val start = "content://com.android.externalstorage.documents/tree/primary%3A"
        for ((length, kept) in listOf(2_000 to true, 2_001 to false)) {
            val folder = start + "M".repeat(length - start.length)
            val file = file("""{"type":"settings","settings":{"recording_folder":"$folder"}}""")

            assertEquals(ImportResult.Imported, backup.import { file })

            assertEquals(
                "$length",
                folder.takeIf { kept },
                settings.settings.first().recordingFolder,
            )
        }
    }

    /** A setting of the wrong type is a damaged file: nothing changes, settings included. */
    @Test
    fun aSettingOfTheWrongTypeChangesNothing() = runTest {
        val before = arrange()
        val values =
            listOf(
                """"theme":5""",
                """"theme":["blue"]""",
                """"theme":{"a":1}""",
                """"pure_black":"maybe"""",
                """"pure_black":2""",
                """"country":44""",
            )
        for (value in values) {
            val file = file(station(1), """{"type":"settings","settings":{$value}}""")

            assertEquals(value, ImportResult.NotABackup, backup.import { file })
            assertUnchanged(value, before)
        }
    }

    // Size and shape.

    /**
     * Nesting as deep as the record cap allows, in a known or unknown place, makes a damaged file:
     * the JSON reader refuses nesting it cannot read without overflowing its stack. A value the app
     * does not know, nested as deep as any real one, is skipped.
     */
    @Test
    fun nestingAsDeepAsTheRecordCapAllowsIsADamagedFile() = runTest {
        val before = arrange()
        val depth = 120_000
        val id = testStationId(1)
        for (record in
            listOf(
                """{"type":"track","note":${nested(depth)},"station_id":"$id","played_at":1,"text":"A"}""",
                """{"note":${nested(depth)},"type":"track","station_id":"$id","played_at":2,"text":"B"}""",
                """{"type":"track","text":${nested(depth)}}""",
                """{"type":"settings","settings":{"theme":${nested(depth)}}}""",
                """{"type":"station","station":{"stationuuid":${nested(depth)}}}""",
                """{"type":"track","note":${"{\"a\":".repeat(depth / 5)}1${"}".repeat(depth / 5)}}""",
            )) {
            assertEquals(record.take(30), ImportResult.NotABackup, backup.import { file(record) })
            assertUnchanged(record.take(30), before)
        }

        val shallow =
            """{"type":"track","note":${nested(20)},"station_id":"$id","played_at":1,"text":"A"}"""
        assertEquals(ImportResult.Imported, backup.import { file(station(1), shallow) })
        assertEquals(listOf("A"), rows("SELECT text FROM tracks"))
    }

    private fun nested(depth: Int) = "[".repeat(depth) + "]".repeat(depth)

    /**
     * A backup has one settings record, and ten are allowed; more make the file too large, and
     * nothing changes. No other kind of record has a cap: a file of more stations the user added
     * and favourites than any real backup is imported, those refused alone included.
     */
    @Test
    fun onlySettingsRecordsHaveACap() = runTest {
        val before = arrange()
        val settingsRecords =
            List(MAX_BACKUP_SETTINGS + 1) { """{"type":"settings","settings":{}}""" }

        assertEquals(ImportResult.TooLarge, backup.import { file(*settingsRecords.toTypedArray()) })
        assertUnchanged("settings", before)
        assertEquals(
            ImportResult.Imported,
            backup.import { file(*settingsRecords.drop(1).toTypedArray()) },
        )

        val own =
            List(1_001) {
                """{"type":"station","station":{"stationuuid":"${testStationId(100 + it)}","name":"Mine $it","url":"https://stream.example/$it"},"source":"own"}"""
            }
        // Favourites of a station the file does not hold: each is refused alone.
        val favourites = List(10_001) { favourite(2, position = it) }
        assertEquals(
            ImportResult.Imported,
            backup.import { fileOfVersion(2, *(own + favourites).toTypedArray()) },
        )
        assertEquals(1_001, count("stations WHERE name LIKE 'Mine %'"))
    }

    // Fuzzing.

    /**
     * Deterministic fuzzing (fixed seeds): an export damaged at random either changes nothing, or
     * imports only what the checks let in. Nothing else escapes.
     */
    @Test
    fun damagedBackupsChangeNothingOrImportOnlyCheckedRecords() = runTest {
        fill(database)
        val whole = export()
        for (seed in 1..120) {
            val before = settings.settings.first() to snapshot(database)

            val result = backup.import { text(damage(whole, Random(seed))) }

            if (result == ImportResult.Imported) assertImportedOnlyChecked("Seed $seed")
            else assertUnchanged("Seed $seed: $result", before)
        }
    }

    // Export.

    /**
     * An export holds the record kinds and fields of docs/data.md (the file), and nothing from the
     * caches, the logos, the recordings, the server list, the Icecast directory's list or the
     * player's messages.
     */
    @Test
    fun anExportHoldsTheDocumentedRecordsAndFieldsAndNothingElse() = runTest {
        fill(database)
        settings.update {
            Settings(
                theme = Theme.Teal,
                mode = Mode.Dark,
                pureBlack = true,
                country = CountryChoice.Chosen(Country("PT")),
                favouritesSort = FavouritesSort.Name,
                favouritesView = FavouritesView.Grid,
            )
        }
        settings.updatePendingMessages { setOf("low_space") }
        val cached = stationRow(9).copy(favicon = "https://cached.example/logo.png")
        database.stationDao().upsert(listOf(cached))
        val list = database.stationDao().insertList(ListEntity(0, "cached-list", T0, T0, 50))
        database.stationDao().insertEntries(listOf(ListEntryEntity(list, 0, cached.id)))
        database.referenceDao().insertLanguages(listOf(LanguageEntity("pt", "portuguese-cache")))
        database.referenceDao().insertServers(listOf(ServerEntity("de9.api.radio-browser.info")))
        database.referenceDao().setRefreshTime(RefreshTimeEntity("languages", T0))
        database.logoDao().upsert(LogoEntity("https://one.example/logo.png", 100, T0, null))
        database
            .icecastDao()
            .insertEntries(
                listOf(
                    IcecastEntryEntity(
                        0,
                        testStationId(8),
                        "Icecast",
                        "https://i.example/",
                        "",
                        "",
                        0,
                    ),
                ),
            )
        database.referenceDao().setRefreshTime(RefreshTimeEntity("icecast", T0))

        val text = export()
        val records = Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }

        val fields =
            records
                .groupBy { it.getValue("type").jsonPrimitive.content }
                .mapValues { (_, all) -> all.flatMap { it.keys }.toSortedSet() }
        assertEquals(
            mapOf(
                "radiohz_backup" to sortedSetOf("type", "types", "version"),
                "settings" to sortedSetOf("type", "settings"),
                "station" to sortedSetOf("type", "station", "source"),
                "station_edit" to sortedSetOf("type", "station_id", "name", "favicon", "homepage"),
                "alarm" to
                    sortedSetOf(
                        "type",
                        "station_id",
                        "hour",
                        "minute",
                        "days",
                        "on",
                        "rise_seconds",
                        "snooze_minutes",
                        "snooze_limit",
                        "play_minutes",
                        "vibrate",
                        "saved_at",
                    ),
                "favourite" to
                    sortedSetOf("type", "station_id", "position", "added_at", "played_at"),
                "session" to
                    sortedSetOf(
                        "type",
                        "id",
                        "station_id",
                        "started_at",
                        "ended_at",
                        "last_heard_at",
                        "sent_song_info",
                    ),
                "track" to sortedSetOf("type", "station_id", "session_id", "played_at", "text"),
            ),
            fields,
        )
        assertEquals(
            listOf(
                "radiohz_backup",
                "settings",
                "station",
                "station_edit",
                "alarm",
                "favourite",
                "session",
                "track",
            ),
            records.map { it.getValue("type").jsonPrimitive.content }.distinct(),
        )
        assertEquals(
            sortedSetOf(
                "theme",
                "wallpaper_colours",
                "mode",
                "pure_black",
                "country",
                "favourites_sort",
                "favourites_view",
                "history",
                "recording",
                "alarms",
                "alarm_snooze_minutes",
                "alarm_snooze_limit",
                "alarm_rise_seconds",
                "alarm_play_minutes",
                "alarm_vibrate",
                "continue_after_pause",
                "start_page",
                "keep_history",
                "keep_recordings",
                "recording_place",
                "recording_format",
                "converted_format",
                "opus_bitrate",
                "aac_bitrate",
                "recording_limit",
                "play_reports",
                "icecast_directory",
                "icecast_update",
                "icecast_wifi_only",
                "buffer_before_playing",
                "keep_trying",
                "song_artwork",
                "song_artwork_wifi_only",
                "cast",
                "cast_through_phone",
                "cast_format",
                "cast_aac_bitrate",
                "cast_opus_bitrate",
                "sleep_timer_minutes",
            ),
            records.nested("settings").flatMap { it.keys }.toSortedSet(),
        )
        assertEquals(
            sortedSetOf(
                "stationuuid",
                "name",
                "url",
                "url_resolved",
                "homepage",
                "favicon",
                "tags",
                "countrycode",
                "state",
                "codec",
                "bitrate",
                "hls",
            ),
            records.nested("station").flatMap { it.keys }.toSortedSet(),
        )
        // Only the stations that favourites, sessions, tracks, edits and alarms refer to.
        assertEquals(
            listOf(testStationId(1), testStationId(2), testStationId(3)),
            records.nested("station").map { it.getValue("stationuuid").jsonPrimitive.content },
        )
        for (absent in
            listOf(
                "cached-list",
                "portuguese-cache",
                "de9.api.radio-browser.info",
                "content://media",
                "a.aac",
                "low_space",
            )) {
            assertTrue(absent, !text.contains(absent))
        }
    }

    // Helpers.

    /** Everything the checks promise of what an import let in. */
    private suspend fun assertImportedOnlyChecked(where: String) {
        storedStations().forEach(::assertStoredStationIsChecked)
        val positions = rows("SELECT position FROM favourites ORDER BY position")
        assertEquals(where, positions.indices.map(Int::toString), positions)
        val latest = (T0 + Duration.ofDays(1)).toEpochMilli()
        assertEquals(
            where,
            0,
            count(
                "sessions WHERE ended_at IS NULL OR ended_at < started_at OR " +
                    "last_heard_at < started_at OR started_at > $latest OR ended_at > $latest " +
                    "OR last_heard_at > $latest",
            ),
        )
        assertEquals(
            where,
            0,
            count("sessions WHERE started_at < 0 OR ended_at < 0 OR last_heard_at < 0"),
        )
        assertEquals(where, 0, count("favourites WHERE added_at > $latest OR played_at > $latest"))
        assertEquals(where, 0, count("favourites WHERE added_at < 0 OR played_at < 0"))
        assertEquals(where, 0, count("tracks WHERE played_at > $latest OR played_at < 0"))
        for (row in rows("SELECT text FROM tracks")) {
            assertTrue(where, row.isNotEmpty())
            assertEquals(where, cleanText(row, TextCap.Song), row)
        }
        for (edit in database.backupDao().stationEdits("", Int.MAX_VALUE)) {
            val station = database.stationDao().stationEntity(edit.stationId)
            assertTrue(where, station != null && station.source != StoredSource.OWN)
            edit.name?.let { assertEquals(where, cleanText(it, TextCap.StationName), it) }
            assertTrue(where, edit.name != "")
            edit.favicon?.let { assertTrue(where, isOwnLogo(it) || webAddress(it) == it) }
            assertTrue(where, edit.favicon != "")
            edit.homepage?.let { assertEquals(where, webAddress(it), it) }
        }
    }

    /** What someone may do to a file: one of a few damages at a time. */
    private fun damage(json: String, random: Random): String {
        val text = StringBuilder(json)
        repeat(1 + random.nextInt(6)) {
            val at = random.nextInt(text.length + 1)
            when (random.nextInt(6)) {
                0 -> if (text.isNotEmpty()) text.deleteCharAt(at.coerceAtMost(text.length - 1))
                1 -> text.insert(at, HOSTILE.random(random))
                2 -> text.setLength(at)
                3 -> {
                    val end = (at + random.nextInt(400)).coerceAtMost(text.length)
                    text.insert(end, text.substring(at, end))
                }
                4 -> if (at < text.length) text.setCharAt(at, random.nextInt(0x3000).toChar())
                else -> text.insert(at, HOSTILE.random(random).repeat(random.nextInt(500)))
            }
        }
        return text.toString()
    }

    private suspend fun arrange(): Pair<Settings, String> {
        fill(database)
        database.stationDao().upsert(listOf(stationRow(9)))
        settings.update { it.copy(theme = Theme.Purple) }
        return settings.settings.first() to snapshot(database)
    }

    private suspend fun assertUnchanged(where: String, before: Pair<Settings, String>) {
        assertEquals(where, before.first, settings.settings.first())
        assertEquals(where, before.second, snapshot(database))
    }

    private suspend fun export(): String =
        ByteArrayOutputStream().also { backup.export { it } }.toString(Charsets.UTF_8)

    private fun text(text: String): InputStream = ByteArrayInputStream(text.toByteArray())

    private fun file(vararg records: String): InputStream = fileOfVersion(1, *records)

    private fun fileOfVersion(version: Int, vararg records: String): InputStream =
        text(
            (listOf("""{"type":"radiohz_backup","version":$version}""") + records).joinToString(
                ",",
                "[",
                "]",
            ),
        )

    private fun station(n: Int, name: String = "Station $n") =
        """{"type":"station","station":{"stationuuid":"${testStationId(n)}","name":"$name","url":"https://stream.example/$n"}}"""

    private fun favourite(n: Int, position: Int, addedAt: Long = 1) =
        """{"type":"favourite","station_id":"${testStationId(n)}","position":$position,"added_at":$addedAt}"""

    /** A session of station 1 that has ended at its last-heard time. */
    private fun session(id: Long, startedAt: Long, lastHeardAt: Long) =
        """{"type":"session","id":$id,"station_id":"${testStationId(1)}","started_at":$startedAt,"ended_at":$lastHeardAt,"last_heard_at":$lastHeardAt,"sent_song_info":true}"""

    /** A track of station 1. */
    private fun track(sessionId: Long, playedAt: Long, text: String) =
        """{"type":"track","station_id":"${testStationId(1)}","session_id":$sessionId,"played_at":$playedAt,"text":"$text"}"""

    private fun List<JsonObject>.nested(type: String): List<JsonObject> = filter {
        it.getValue("type").jsonPrimitive.content == type
    }
        .map { it.getValue(type).jsonObject }

    private suspend fun storedStations(): List<StationEntity> =
        rows("SELECT id FROM stations ORDER BY id").map {
            checkNotNull(database.stationDao().station(it).first())
        }

    private fun count(table: String): Int = single("SELECT COUNT(*) FROM $table")!!.toInt()

    private fun single(sql: String): String? = rows(sql).firstOrNull()

    private fun rows(sql: String): List<String> =
        database.openHelper.readableDatabase.query(sql).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    /** [bytes], then a failure to read, as when the file changes while it is read. */
    private class FailingStream(private val bytes: ByteArray) : InputStream() {
        private var read = 0

        override fun read(): Int =
            if (read < bytes.size) bytes[read++].toInt() and 0xFF
            else throw IOException("The file changed")
    }

    private companion object {
        const val SESSION_TIMES =
            "SELECT started_at || '|' || ended_at || '|' || last_heard_at FROM sessions"

        val HOSTILE =
            listOf(
                "\"",
                "\\",
                "[",
                "]",
                "{",
                "}",
                ",",
                ":",
                "null",
                "1e999999",
                "-1",
                "9223372036854775807",
                "-9223372036854775808",
                "99999999999999999999",
                "{\"type\":\"radiohz_backup\",\"version\":1},",
                "{\"type\":\"track\",\"station_id\":\"x\",\"played_at\":1,\"text\":\"a\"},",
                "\"stationuuid\":\"../x\",",
                "\"url\":\"file:///etc/passwd\",",
                "\"played_at\":9223372036854775807,",
                "\"started_at\":-9223372036854775808,",
                "\\u0000",
                "\\u202E",
                "\\uD800",
                "\u0000",
                "🎵",
            )
    }
}
