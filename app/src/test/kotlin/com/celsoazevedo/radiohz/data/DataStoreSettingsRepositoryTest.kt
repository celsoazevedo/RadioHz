package com.celsoazevedo.radiohz.data

import android.content.Context
import android.telephony.TelephonyManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.data.model.BufferBeforePlaying
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** docs/settings.md: the settings, their storage keys and values, and the player's messages. */
@RunWith(AndroidJUnit4::class)
class DataStoreSettingsRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    @get:Rule val log = DebugLogLines()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = scope) {
            File(folder.root, "settings.preferences_pb")
        }
    }
    private var automatic: Country? = Country("GB")

    private fun repository(wallpaperAvailable: Boolean = true) =
        DataStoreSettingsRepository(store, wallpaperAvailable) { automatic }

    @After fun close() = scope.cancel()

    /**
     * docs/features/settings-and-menu.md, the debug log: each change of a setting, by its storage
     * key and new value; for the recordings' folder only that it changed, as its address holds the
     * folder's name.
     */
    @Test
    fun aChangeGoesInTheDebugLogByKeyAndValue() = runTest {
        log.on()
        val repository = repository()

        repository.update { it.copy(theme = Theme.Pink) }
        repository.update { it }
        repository.update {
            it.copy(recordingPlace = RecordingPlace.Folder, recordingFolder = TREE)
        }

        assertEquals(
            listOf(
                "settings: theme = pink",
                "settings: recording_place = folder, recording_folder changed",
            ),
            log.lines("settings: "),
        )
    }

    @Test
    fun whileTheDebugLogIsOffAChangeLogsNothing() = runTest {
        repository().update { it.copy(theme = Theme.Pink) }

        assertEquals(emptyList<String>(), log.lines())
    }

    @Test
    fun aSettingNotStoredHasItsDefault() = runTest {
        assertEquals(Settings(), repository().settings.first())
        assertEquals(emptyMap<Preferences.Key<*>, Any>(), store.data.first().asMap())
    }

    /**
     * docs/settings.md: History and Recording on, Continue after a pause off, the Automatic start
     * page, history kept for 3 months, recordings kept for ever with no limit on their length; the
     * Icecast directory off, its list updated every 2 weeks, on any network; Buffer before playing
     * Standard, 2.5 seconds, and Keep trying for 2 minutes; Song artwork off, and only on Wi-Fi;
     * Cast on, not through the phone.
     */
    @Test
    fun theSwitchesStartPageAndKeepingHaveTheirDocumentedDefaults() = runTest {
        val settings = repository().settings.first()

        assertEquals(true, settings.history)
        assertEquals(true, settings.recording)
        assertEquals(false, settings.continueAfterPause)
        assertEquals(StartPage.Automatic, settings.startPage)
        assertEquals(KeepFor.ThreeMonths, settings.keepHistory)
        assertEquals(KeepFor.Forever, settings.keepRecordings)
        assertEquals(RecordingLimit.NoLimit, settings.recordingLimit)
        assertEquals(true, settings.playReports)
        assertEquals(false, settings.icecastDirectory)
        assertEquals(IcecastUpdate.EveryTwoWeeks, settings.icecastUpdate)
        assertEquals(false, settings.icecastWifiOnly)
        assertEquals(BufferBeforePlaying.Standard, settings.bufferBeforePlaying)
        assertEquals(2_500L, settings.bufferBeforePlaying.millis)
        assertEquals(KeepTrying.TwoMinutes, settings.keepTrying)
        assertEquals(120_000L, settings.keepTrying.millis)
        assertEquals(false, settings.songArtwork)
        assertEquals(true, settings.songArtworkWifiOnly)
        assertEquals(true, settings.cast)
        assertEquals(false, settings.castThroughPhone)
        assertEquals(CastFormat.Automatic, settings.castFormat)
        assertEquals(256, settings.castAacBitrate)
        assertEquals(160, settings.castOpusBitrate)
    }

    @Test
    fun valuesAreStoredUnderTheirKeysAsTheDocumentedStrings() = runTest {
        repository().update {
            Settings(
                theme = Theme.Graphite,
                wallpaperColours = true,
                mode = Mode.Dark,
                pureBlack = true,
                country = CountryChoice.Chosen(Country("PT")),
                favouritesSort = FavouritesSort.RecentlyPlayed,
                favouritesView = FavouritesView.Grid,
                history = false,
                recording = false,
                continueAfterPause = true,
                alarms = false,
                alarmsTab = false,
                newAlarms =
                    AlarmChoices(15, snoozeLimit = null, 0, playMinutes = 120, vibrate = true),
                startPage = StartPage.Favourites,
                keepHistory = KeepFor.OneYear,
                keepRecordings = KeepFor.SixMonths,
                recordingPlace = RecordingPlace.Folder,
                recordingFolder = TREE,
                recordingConversion = RecordingConversion.AlwaysConvert,
                convertedFormat = ConvertedFormat.Aac,
                opusBitrate = 160,
                aacBitrate = 192,
                recordingLimit = RecordingLimit.TwentyFourHours,
                playReports = false,
                icecastDirectory = true,
                icecastUpdate = IcecastUpdate.EveryTwoWeeks,
                icecastWifiOnly = false,
                bufferBeforePlaying = BufferBeforePlaying.Longer,
                keepTrying = KeepTrying.TenMinutes,
                songArtwork = true,
                songArtworkWifiOnly = false,
                cast = false,
                castThroughPhone = true,
                castFormat = CastFormat.Opus,
                castAacBitrate = 320,
                castOpusBitrate = 96,
                sleepTimerMinutes = 50,
            )
        }

        assertEquals(
            mapOf(
                "theme" to "graphite",
                "wallpaper_colours" to true,
                "mode" to "dark",
                "pure_black" to true,
                "country" to "PT",
                "favourites_sort" to "recently_played",
                "favourites_view" to "grid",
                "history" to false,
                "recording" to false,
                "alarms" to false,
                "alarms_tab" to false,
                "alarm_snooze_minutes" to 15,
                "alarm_snooze_limit" to 0,
                "alarm_rise_seconds" to 0,
                "alarm_play_minutes" to 120,
                "alarm_vibrate" to true,
                "continue_after_pause" to true,
                "start_page" to "favourites",
                "keep_history" to "one_year",
                "keep_recordings" to "six_months",
                "recording_place" to "folder",
                "recording_folder" to TREE,
                "recording_format" to "always_convert",
                "converted_format" to "aac",
                "opus_bitrate" to 160,
                "aac_bitrate" to 192,
                "recording_limit" to "24_hours",
                "play_reports" to false,
                "icecast_directory" to true,
                "icecast_update" to "every_2_weeks",
                "icecast_wifi_only" to false,
                "buffer_before_playing" to "longer",
                "keep_trying" to "10_minutes",
                "song_artwork" to true,
                "song_artwork_wifi_only" to false,
                "cast" to false,
                "cast_through_phone" to true,
                "cast_format" to "opus",
                "cast_aac_bitrate" to 320,
                "cast_opus_bitrate" to 96,
                "sleep_timer_minutes" to 50,
            ),
            store.data.first().asMap().mapKeys { it.key.name },
        )
    }

    @Test
    fun everyValueHasItsOwnString() = runTest {
        val strings = mutableSetOf<String>()
        for (theme in Theme.entries) {
            repository().update { it.copy(theme = theme) }
            strings += checkNotNull(stored("theme"))
            assertEquals(theme, repository().settings.first().theme)
        }
        assertEquals(
            setOf(
                "orange",
                "yellow",
                "lime",
                "green",
                "teal",
                "blue",
                "purple",
                "pink",
                "graphite",
            ),
            strings,
        )
        for ((sort, string) in
            FavouritesSort.entries.zip(
                listOf("your_order", "name", "recently_played", "recently_added"),
            )) {
            repository().update { it.copy(favouritesSort = sort) }
            assertEquals(string, stored("favourites_sort"))
        }
        for ((mode, string) in Mode.entries.zip(listOf("system", "light", "dark"))) {
            repository().update { it.copy(mode = mode) }
            assertEquals(string, stored("mode"))
        }
        repository().update { it.copy(favouritesView = FavouritesView.List) }
        assertEquals("list", stored("favourites_view"))
        for ((page, string) in
            StartPage.entries.zip(
                listOf("automatic", "stations", "favourites", "history", "alarms"),
            )) {
            repository().update { it.copy(startPage = page) }
            assertEquals(string, stored("start_page"))
            assertEquals(page, repository().settings.first().startPage)
        }
        val periods = listOf("forever", "one_year", "six_months", "three_months", "one_month")
        for ((keep, string) in KeepFor.entries.zip(periods)) {
            repository().update { it.copy(keepHistory = keep, keepRecordings = keep) }
            assertEquals(string, stored("keep_history"))
            assertEquals(string, stored("keep_recordings"))
            assertEquals(keep, repository().settings.first().keepHistory)
            assertEquals(keep, repository().settings.first().keepRecordings)
        }
        for ((place, string) in
            RecordingPlace.entries.zip(listOf("phone", "sd_card", "usb", "folder"))) {
            repository().update { it.copy(recordingPlace = place) }
            assertEquals(string, stored("recording_place"))
            assertEquals(place, repository().settings.first().recordingPlace)
        }
        for ((conversion, string) in
            RecordingConversion.entries.zip(listOf("automatic", "always_convert"))) {
            repository().update { it.copy(recordingConversion = conversion) }
            assertEquals(string, stored("recording_format"))
            assertEquals(conversion, repository().settings.first().recordingConversion)
        }
        for ((format, string) in ConvertedFormat.entries.zip(listOf("opus", "aac", "flac"))) {
            repository().update { it.copy(convertedFormat = format) }
            assertEquals(string, stored("converted_format"))
            assertEquals(format, repository().settings.first().convertedFormat)
        }
        for ((format, string) in
            CastFormat.entries.zip(listOf("automatic", "aac", "opus", "flac"))) {
            repository().update { it.copy(castFormat = format) }
            assertEquals(string, stored("cast_format"))
            assertEquals(format, repository().settings.first().castFormat)
        }
        for ((limit, string) in
            RecordingLimit.entries.zip(
                listOf("6_hours", "12_hours", "24_hours", "48_hours", "no_limit"),
            )) {
            repository().update { it.copy(recordingLimit = limit) }
            assertEquals(string, stored("recording_limit"))
            assertEquals(limit, repository().settings.first().recordingLimit)
        }
        for ((update, string) in
            IcecastUpdate.entries.zip(listOf("every_week", "every_2_weeks", "every_month"))) {
            repository().update { it.copy(icecastUpdate = update) }
            assertEquals(string, stored("icecast_update"))
            assertEquals(update, repository().settings.first().icecastUpdate)
        }
        for ((buffer, string) in
            BufferBeforePlaying.entries.zip(listOf("shorter", "standard", "longer"))) {
            repository().update { it.copy(bufferBeforePlaying = buffer) }
            assertEquals(string, stored("buffer_before_playing"))
            assertEquals(buffer, repository().settings.first().bufferBeforePlaying)
        }
        for ((keepTrying, string) in
            KeepTrying.entries.zip(listOf("2_minutes", "10_minutes", "until_stopped"))) {
            repository().update { it.copy(keepTrying = keepTrying) }
            assertEquals(string, stored("keep_trying"))
            assertEquals(keepTrying, repository().settings.first().keepTrying)
        }
    }

    /** Each choice of a new alarm, the two endless ones too; one not offered is the default. */
    @Test
    fun whatANewAlarmStartsWithIsReadBackAsChosen() = runTest {
        assertEquals(AlarmChoices(5, null, 30, 30, false), repository().settings.first().newAlarms)
        val offered =
            Alarm.SNOOZES.map { AlarmChoices(snoozeMinutes = it) } +
                Alarm.SNOOZE_LIMITS.map { AlarmChoices(snoozeLimit = it) } +
                Alarm.RISES.map { AlarmChoices(riseSeconds = it) } +
                Alarm.LENGTHS.map { AlarmChoices(playMinutes = it) }
        for (choices in offered) {
            repository().update { it.copy(newAlarms = choices) }
            assertEquals(choices, repository().settings.first().newAlarms)
        }

        repository().update { it.copy(newAlarms = AlarmChoices(7, 2, 45, 31, vibrate = true)) }
        assertEquals(AlarmChoices(vibrate = true), repository().settings.first().newAlarms)
    }

    /** docs/settings.md: the bitrates offered, and the defaults, Opus 128 and AAC 96 kbit/s. */
    @Test
    fun eachConvertedFormatKeepsItsOwnBitrate() = runTest {
        assertEquals(listOf(64, 96, 128, 160, 192), ConvertedFormat.Opus.bitrates)
        assertEquals(listOf(64, 96, 128, 160, 192), ConvertedFormat.Aac.bitrates)
        assertEquals(emptyList<Int>(), ConvertedFormat.Flac.bitrates)
        assertEquals(96, Settings().opusBitrate)
        assertEquals(128, Settings().aacBitrate)
        assertEquals(RecordingConversion.Automatic, Settings().recordingConversion)
        assertEquals(ConvertedFormat.Opus, Settings().convertedFormat)

        repository().update { it.copy(convertedFormat = ConvertedFormat.Aac, aacBitrate = 64) }
        repository().update { it.copy(convertedFormat = ConvertedFormat.Opus, opusBitrate = 192) }

        val settings = repository().settings.first()
        assertEquals(64, settings.bitrateOf(ConvertedFormat.Aac))
        assertEquals(192, settings.bitrateOf(ConvertedFormat.Opus))
        assertEquals(0, settings.bitrateOf(ConvertedFormat.Flac))
    }

    /** A converted format the phone cannot encode falls back as Automatic does: Opus, AAC, FLAC. */
    @Test
    fun aConvertedFormatThePhoneCannotEncodeFallsBack() {
        val all = ConvertedFormat.entries
        assertEquals(ConvertedFormat.Flac, ConvertedFormat.Flac.orFallback(all))
        assertEquals(
            ConvertedFormat.Aac,
            ConvertedFormat.Opus.orFallback(all - ConvertedFormat.Opus),
        )
        assertEquals(
            ConvertedFormat.Flac,
            ConvertedFormat.Aac.orFallback(listOf(ConvertedFormat.Flac)),
        )
        assertEquals(
            ConvertedFormat.Opus,
            ConvertedFormat.Flac.orFallback(all - ConvertedFormat.Flac),
        )
        assertNull(ConvertedFormat.Opus.orFallback(emptyList()))
    }

    /**
     * A stored theme that is not one of the app's, such as "amber", or "wallpaper", which is a
     * switch of its own, reads as the default.
     */
    @Test
    fun aStoredThemeThatIsNotOneOfTheAppsIsTheDefault() = runTest {
        for (stored in listOf("amber", "wallpaper")) {
            store.edit { it[stringPreferencesKey("theme")] = stored }

            assertEquals(stored, Theme.Blue, repository().settings.first().theme)
            assertEquals(stored, false, repository().settings.first().wallpaperColours)
        }
    }

    /** docs/settings.md: the wallpaper colours are off by default and keep the theme chosen. */
    @Test
    fun theWallpaperColoursKeepTheThemeForWhenTheyGoOff() = runTest {
        assertEquals(false, repository().settings.first().wallpaperColours)
        repository().update { it.copy(theme = Theme.Pink) }

        repository().update { it.copy(wallpaperColours = true) }
        assertEquals(true, store.data.first()[booleanPreferencesKey("wallpaper_colours")])
        assertEquals(Theme.Pink, repository().settings.first().theme)
        assertEquals("pink", stored("theme"))

        repository().update { it.copy(wallpaperColours = false) }
        assertEquals(Settings(theme = Theme.Pink), repository().settings.first())
    }

    @Test
    fun automaticIsStoredAsNoCountry() = runTest {
        repository().update { it.copy(country = CountryChoice.Chosen(Country("PT"))) }

        repository().update { it.copy(country = CountryChoice.Automatic) }

        assertNull(store.data.first()[stringPreferencesKey("country")])
    }

    /**
     * docs/settings.md, rules: the wallpaper colours restored onto Android 11 are off there, and
     * the theme kept applies.
     */
    @Test
    fun aSettingThePhoneCannotApplyFallsBackToItsDefault() = runTest {
        repository(wallpaperAvailable = true).update {
            it.copy(theme = Theme.Teal, wallpaperColours = true)
        }

        val older = repository(wallpaperAvailable = false).settings.first()
        assertEquals(false, older.wallpaperColours)
        assertEquals(Theme.Teal, older.theme)
        assertEquals(true, repository(wallpaperAvailable = true).settings.first().wallpaperColours)
    }

    @Test
    fun anUnknownStoredValueIsItsDefault() = runTest {
        store.edit {
            it[stringPreferencesKey("theme")] = "Blue"
            it[stringPreferencesKey("mode")] = "night"
            it[stringPreferencesKey("country")] = "ZZ"
            it[stringPreferencesKey("favourites_sort")] = "YourOrder"
            it[stringPreferencesKey("start_page")] = "History"
            it[stringPreferencesKey("keep_history")] = "ThreeMonths"
            it[stringPreferencesKey("keep_recordings")] = "3_months"
            it[stringPreferencesKey("recording_place")] = "SdCard"
            it[stringPreferencesKey("recording_folder")] = "content://com.example.cloud/tree/a"
            it[stringPreferencesKey("recording_format")] = "AlwaysConvert"
            it[stringPreferencesKey("converted_format")] = "mp3"
            it[intPreferencesKey("opus_bitrate")] = 127
            it[intPreferencesKey("aac_bitrate")] = 320
            it[stringPreferencesKey("recording_limit")] = "6 hours"
            it[stringPreferencesKey("buffer_before_playing")] = "Longer"
            it[stringPreferencesKey("keep_trying")] = "forever"
            it[intPreferencesKey("sleep_timer_minutes")] = 721
        }

        assertEquals(Settings(), repository().settings.first())
    }

    /** docs/settings.md: the sleep timer's length is any whole number of minutes from 1 to 720. */
    @Test
    fun theSleepTimersLengthIsKeptFromOneTo720Minutes() = runTest {
        assertEquals(15, Settings().sleepTimerMinutes)
        for (minutes in listOf(1, 50, 720)) {
            repository().update { it.copy(sleepTimerMinutes = minutes) }
            assertEquals(minutes, repository().settings.first().sleepTimerMinutes)
        }
        for (minutes in listOf(0, -5, 721)) {
            store.edit { it[intPreferencesKey("sleep_timer_minutes")] = minutes }
            assertEquals(15, repository().settings.first().sleepTimerMinutes)
        }
    }

    @Test
    fun theStationsCountryIsTheChosenOneOrThePhonesOwn() = runTest {
        assertEquals(Country("GB"), repository().stationsCountry.first())

        repository().update { it.copy(country = CountryChoice.Chosen(Country("PT"))) }
        assertEquals(Country("PT"), repository().stationsCountry.first())

        repository().update { it.copy(country = CountryChoice.Automatic) }
        automatic = null
        assertNull(repository().stationsCountry.first())
    }

    @Test
    fun thePhonesCountryIsTheSimsThenTheNetworksThenTheRegion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val telephony = shadowOf(context.getSystemService(TelephonyManager::class.java))
        val region = Locale.getDefault()
        try {
            Locale.setDefault(Locale.Builder().setLanguage("en").setRegion("IE").build())
            assertEquals(Country("IE"), phoneCountry(context))

            telephony.setNetworkCountryIso("fr")
            assertEquals(Country("FR"), phoneCountry(context))

            telephony.setSimCountryIso("pt")
            assertEquals(Country("PT"), phoneCountry(context))
        } finally {
            Locale.setDefault(region)
        }
    }

    /** docs/settings.md, kept for the player: not settings, so not in [Settings]. */
    @Test
    fun pendingMessagesAreKeptApartFromTheSettings() = runTest {
        val repository = repository()
        repository.updatePendingMessages { it + "low_space" + "recording_lost" }
        repository.updatePendingMessages { it - "low_space" }

        assertEquals(setOf("recording_lost"), repository.pendingMessages.first())
        assertEquals(Settings(), repository.settings.first())

        repository.updatePendingMessages { emptySet() }
        assertEquals(emptyMap<Preferences.Key<*>, Any>(), store.data.first().asMap())
    }

    @Test
    fun updatingSettingsKeepsThePendingMessages() = runTest {
        repository().updatePendingMessages { setOf("recording_interrupted") }

        repository().update { it.copy(theme = Theme.Teal) }

        assertEquals(setOf("recording_interrupted"), repository().pendingMessages.first())
    }

    private suspend fun stored(key: String): String? = store.data.first()[stringPreferencesKey(key)]

    private companion object {
        const val TREE =
            "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FMine"
    }
}
