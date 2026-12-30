package com.celsoazevedo.radiohz.data

import android.content.Context
import android.telephony.TelephonyManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.celsoazevedo.radiohz.data.api.countryCodeOrEmpty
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
import com.celsoazevedo.radiohz.data.model.SLEEP_TIMER_MINUTES
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.data.validation.MAX_ADDRESS_LENGTH
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The settings as stored (docs/settings.md, storage keys): each value under its key, null when it
 * is not stored. The backup file holds the same record, so both read and write it here.
 */
@Serializable
internal data class StoredSettings(
    val theme: String? = null,
    @SerialName("wallpaper_colours") val wallpaperColours: Boolean? = null,
    val mode: String? = null,
    @SerialName("pure_black") val pureBlack: Boolean? = null,
    val country: String? = null,
    @SerialName("favourites_sort") val favouritesSort: String? = null,
    @SerialName("favourites_view") val favouritesView: String? = null,
    val history: Boolean? = null,
    val recording: Boolean? = null,
    @SerialName("continue_after_pause") val continueAfterPause: Boolean? = null,
    val alarms: Boolean? = null,
    @SerialName("alarms_tab") val alarmsTab: Boolean? = null,
    @SerialName("alarm_snooze_minutes") val alarmSnoozeMinutes: Int? = null,
    @SerialName("alarm_snooze_limit") val alarmSnoozeLimit: Int? = null,
    @SerialName("alarm_rise_seconds") val alarmRiseSeconds: Int? = null,
    @SerialName("alarm_play_minutes") val alarmPlayMinutes: Int? = null,
    @SerialName("alarm_vibrate") val alarmVibrate: Boolean? = null,
    @SerialName("start_page") val startPage: String? = null,
    @SerialName("keep_history") val keepHistory: String? = null,
    @SerialName("keep_recordings") val keepRecordings: String? = null,
    @SerialName("recording_place") val recordingPlace: String? = null,
    @SerialName("recording_folder") val recordingFolder: String? = null,
    @SerialName("recording_format") val recordingFormat: String? = null,
    @SerialName("converted_format") val convertedFormat: String? = null,
    @SerialName("opus_bitrate") val opusBitrate: Int? = null,
    @SerialName("aac_bitrate") val aacBitrate: Int? = null,
    @SerialName("recording_limit") val recordingLimit: String? = null,
    @SerialName("play_reports") val playReports: Boolean? = null,
    @SerialName("icecast_directory") val icecastDirectory: Boolean? = null,
    @SerialName("icecast_update") val icecastUpdate: String? = null,
    @SerialName("icecast_wifi_only") val icecastWifiOnly: Boolean? = null,
    @SerialName("buffer_before_playing") val bufferBeforePlaying: String? = null,
    @SerialName("keep_trying") val keepTrying: String? = null,
    @SerialName("song_artwork") val songArtwork: Boolean? = null,
    @SerialName("song_artwork_wifi_only") val songArtworkWifiOnly: Boolean? = null,
    val cast: Boolean? = null,
    @SerialName("cast_through_phone") val castThroughPhone: Boolean? = null,
    @SerialName("cast_format") val castFormat: String? = null,
    @SerialName("cast_aac_bitrate") val castAacBitrate: Int? = null,
    @SerialName("cast_opus_bitrate") val castOpusBitrate: Int? = null,
    @SerialName("sleep_timer_minutes") val sleepTimerMinutes: Int? = null,
)

/**
 * The settings these stored values give on this phone: a value that is missing, unknown or that the
 * phone cannot apply gives its default, so Wallpaper colours are off without [wallpaperAvailable].
 */
internal fun StoredSettings.toSettings(wallpaperAvailable: Boolean): Settings {
    val defaults = Settings()
    return Settings(
        theme = THEMES.parse(theme) ?: defaults.theme,
        wallpaperColours = wallpaperAvailable && (wallpaperColours ?: defaults.wallpaperColours),
        mode = MODES.parse(mode) ?: defaults.mode,
        pureBlack = pureBlack ?: defaults.pureBlack,
        country = isoCountryOrNull(country)?.let(CountryChoice::Chosen) ?: CountryChoice.Automatic,
        favouritesSort = SORTS.parse(favouritesSort) ?: defaults.favouritesSort,
        favouritesView = VIEWS.parse(favouritesView) ?: defaults.favouritesView,
        history = history ?: defaults.history,
        recording = recording ?: defaults.recording,
        continueAfterPause = continueAfterPause ?: defaults.continueAfterPause,
        alarms = alarms ?: defaults.alarms,
        alarmsTab = alarmsTab,
        newAlarms = newAlarms(defaults.newAlarms),
        startPage = START_PAGES.parse(startPage) ?: defaults.startPage,
        keepHistory = KEEP_FOR.parse(keepHistory) ?: defaults.keepHistory,
        keepRecordings = KEEP_FOR.parse(keepRecordings) ?: defaults.keepRecordings,
        recordingPlace = recordingPlaceOrNull(recordingPlace) ?: defaults.recordingPlace,
        recordingFolder =
            recordingFolder?.takeIf {
                it.startsWith(STORAGE_TREES) && it.length <= MAX_ADDRESS_LENGTH
            },
        recordingConversion = CONVERSIONS.parse(recordingFormat) ?: defaults.recordingConversion,
        convertedFormat = CONVERTED.parse(convertedFormat) ?: defaults.convertedFormat,
        opusBitrate =
            opusBitrate.takeIf { it in ConvertedFormat.Opus.bitrates } ?: defaults.opusBitrate,
        aacBitrate =
            aacBitrate.takeIf { it in ConvertedFormat.Aac.bitrates } ?: defaults.aacBitrate,
        recordingLimit = RECORDING_LIMITS.parse(recordingLimit) ?: defaults.recordingLimit,
        playReports = playReports ?: defaults.playReports,
        icecastDirectory = icecastDirectory ?: defaults.icecastDirectory,
        icecastUpdate = ICECAST_UPDATES.parse(icecastUpdate) ?: defaults.icecastUpdate,
        icecastWifiOnly = icecastWifiOnly ?: defaults.icecastWifiOnly,
        bufferBeforePlaying = BUFFERS.parse(bufferBeforePlaying) ?: defaults.bufferBeforePlaying,
        keepTrying = KEEP_TRYING.parse(keepTrying) ?: defaults.keepTrying,
        songArtwork = songArtwork ?: defaults.songArtwork,
        songArtworkWifiOnly = songArtworkWifiOnly ?: defaults.songArtworkWifiOnly,
        cast = cast ?: defaults.cast,
        castThroughPhone = castThroughPhone ?: defaults.castThroughPhone,
        castFormat = CAST_FORMATS.parse(castFormat) ?: defaults.castFormat,
        castAacBitrate =
            castAacBitrate.takeIf { it in ConvertedFormat.Aac.castBitrates }
                ?: defaults.castAacBitrate,
        castOpusBitrate =
            castOpusBitrate.takeIf { it in ConvertedFormat.Opus.castBitrates }
                ?: defaults.castOpusBitrate,
        sleepTimerMinutes =
            sleepTimerMinutes.takeIf { it in SLEEP_TIMER_MINUTES } ?: defaults.sleepTimerMinutes,
    )
}

/** What a new alarm starts with; each choice not stored, or not offered, is that of [defaults]. */
private fun StoredSettings.newAlarms(defaults: AlarmChoices) =
    AlarmChoices(
        snoozeMinutes = alarmSnoozeMinutes.takeIf { it in Alarm.SNOOZES } ?: defaults.snoozeMinutes,
        snoozeLimit = endless(alarmSnoozeLimit, Alarm.SNOOZE_LIMITS, defaults.snoozeLimit),
        riseSeconds = alarmRiseSeconds.takeIf { it in Alarm.RISES } ?: defaults.riseSeconds,
        playMinutes = endless(alarmPlayMinutes, Alarm.LENGTHS, defaults.playMinutes),
        vibrate = alarmVibrate ?: defaults.vibrate,
    )

/** The one of [offered] that [stored] says, 0 for the endless one, null; or else [default]. */
private fun endless(stored: Int?, offered: List<Int?>, default: Int?): Int? {
    if (stored == null) return default
    val choice = stored.takeIf { it != 0 }
    return if (choice in offered) choice else default
}

/** The stored values of [Settings]; Automatic is stored as no country. */
internal fun Settings.toStored() =
    StoredSettings(
        theme = THEMES.stored(theme),
        wallpaperColours = wallpaperColours,
        mode = MODES.stored(mode),
        pureBlack = pureBlack,
        country = (country as? CountryChoice.Chosen)?.country?.code,
        favouritesSort = SORTS.stored(favouritesSort),
        favouritesView = VIEWS.stored(favouritesView),
        history = history,
        recording = recording,
        continueAfterPause = continueAfterPause,
        alarms = alarms,
        alarmsTab = alarmsTab,
        alarmSnoozeMinutes = newAlarms.snoozeMinutes,
        alarmSnoozeLimit = newAlarms.snoozeLimit ?: 0,
        alarmRiseSeconds = newAlarms.riseSeconds,
        alarmPlayMinutes = newAlarms.playMinutes ?: 0,
        alarmVibrate = newAlarms.vibrate,
        startPage = START_PAGES.stored(startPage),
        keepHistory = KEEP_FOR.stored(keepHistory),
        keepRecordings = KEEP_FOR.stored(keepRecordings),
        recordingPlace = storedPlace(recordingPlace),
        recordingFolder = recordingFolder,
        recordingFormat = CONVERSIONS.stored(recordingConversion),
        convertedFormat = CONVERTED.stored(convertedFormat),
        opusBitrate = opusBitrate,
        aacBitrate = aacBitrate,
        recordingLimit = RECORDING_LIMITS.stored(recordingLimit),
        playReports = playReports,
        icecastDirectory = icecastDirectory,
        icecastUpdate = ICECAST_UPDATES.stored(icecastUpdate),
        icecastWifiOnly = icecastWifiOnly,
        bufferBeforePlaying = BUFFERS.stored(bufferBeforePlaying),
        keepTrying = KEEP_TRYING.stored(keepTrying),
        songArtwork = songArtwork,
        songArtworkWifiOnly = songArtworkWifiOnly,
        cast = cast,
        castThroughPhone = castThroughPhone,
        castFormat = CAST_FORMATS.stored(castFormat),
        castAacBitrate = castAacBitrate,
        castOpusBitrate = castOpusBitrate,
        sleepTimerMinutes = sleepTimerMinutes,
    )

/** The country with ISO 3166-1 alpha-2 code [raw], in any case, if the phone knows it. */
internal fun isoCountryOrNull(raw: String?): Country? =
    countryCodeOrEmpty(raw).takeIf { it in ISO_COUNTRIES }?.let(::Country)

/**
 * The phone's own country (docs/settings.md, country, Automatic): the SIM's, then the network's,
 * then the phone's region; null when none of them is a country.
 */
internal fun phoneCountry(context: Context): Country? {
    val telephony = context.getSystemService(TelephonyManager::class.java)
    return listOf(
            { telephony?.simCountryIso },
            { telephony?.networkCountryIso },
            { Locale.getDefault().country },
        )
        .firstNotNullOfOrNull { isoCountryOrNull(it()) }
}

/**
 * The storage key of the message that the settings were found damaged and replaced by the defaults,
 * kept with the player's messages not yet shown (docs/settings.md, kept for the player).
 */
internal const val SETTINGS_RESET_MESSAGE = "settings_reset"

/**
 * What the settings store holds in place of a damaged file (docs/data.md, damage to each store):
 * the defaults, and the message that says so, shown once.
 */
internal fun replacedSettings(): Preferences =
    preferencesOf(stringSetPreferencesKey(PENDING_MESSAGES_KEY) to setOf(SETTINGS_RESET_MESSAGE))

/** The key of the player's messages not yet shown. */
private const val PENDING_MESSAGES_KEY = "pending_messages"

/**
 * The settings in a preferences DataStore, with the keys of docs/settings.md.
 *
 * @param wallpaperAvailable Whether the phone has wallpaper colours: Android 12 and later.
 * @param automaticCountry The phone's own country, for Automatic ([phoneCountry]).
 */
internal class DataStoreSettingsRepository(
    private val store: DataStore<Preferences>,
    private val wallpaperAvailable: Boolean,
    automaticCountry: () -> Country?,
) : SettingsRepository {
    override val settings: Flow<Settings> =
        store.data.map { it.stored().toSettings(wallpaperAvailable) }.distinctUntilChanged()

    override suspend fun update(transform: (Settings) -> Settings) {
        store.edit { preferences ->
            val current = preferences.stored().toSettings(wallpaperAvailable)
            val updated = transform(current)
            preferences.write(updated.toStored())
            if (DebugLog.on.value) logChanges(current.toStored(), updated.toStored())
        }
    }

    override val stationsCountry: Flow<Country?> =
        settings
            .map { settings ->
                when (val choice = settings.country) {
                    is CountryChoice.Chosen -> choice.country
                    CountryChoice.Automatic -> automaticCountry()
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    // Read again with each change to the settings, as stationsCountry reads it, so the two agree.
    override val automaticCountry: Flow<Country?> =
        settings.map { automaticCountry() }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override val pendingMessages: Flow<Set<String>> =
        store.data.map { it[PENDING_MESSAGES].orEmpty() }.distinctUntilChanged()

    override suspend fun updatePendingMessages(transform: (Set<String>) -> Set<String>) {
        store.edit { preferences ->
            val messages = transform(preferences[PENDING_MESSAGES].orEmpty())
            if (messages.isEmpty()) preferences.remove(PENDING_MESSAGES)
            else preferences[PENDING_MESSAGES] = messages
        }
    }

    override val debugLog: Flow<Boolean> =
        store.data.map { it[DEBUG_LOG] ?: false }.distinctUntilChanged()

    override suspend fun setDebugLog(on: Boolean) {
        store.edit { if (on) it[DEBUG_LOG] = true else it.remove(DEBUG_LOG) }
    }

    private fun Preferences.stored() =
        StoredSettings(
            theme = this[THEME],
            wallpaperColours = this[WALLPAPER_COLOURS],
            mode = this[MODE],
            pureBlack = this[PURE_BLACK],
            country = this[COUNTRY],
            favouritesSort = this[FAVOURITES_SORT],
            favouritesView = this[FAVOURITES_VIEW],
            history = this[HISTORY],
            recording = this[RECORDING],
            continueAfterPause = this[CONTINUE_AFTER_PAUSE],
            alarms = this[ALARMS],
            alarmsTab = this[ALARMS_TAB],
            alarmSnoozeMinutes = this[ALARM_SNOOZE_MINUTES],
            alarmSnoozeLimit = this[ALARM_SNOOZE_LIMIT],
            alarmRiseSeconds = this[ALARM_RISE_SECONDS],
            alarmPlayMinutes = this[ALARM_PLAY_MINUTES],
            alarmVibrate = this[ALARM_VIBRATE],
            startPage = this[START_PAGE],
            keepHistory = this[KEEP_HISTORY],
            keepRecordings = this[KEEP_RECORDINGS],
            recordingPlace = this[RECORDING_PLACE],
            recordingFolder = this[RECORDING_FOLDER],
            recordingFormat = this[RECORDING_FORMAT],
            convertedFormat = this[CONVERTED_FORMAT],
            opusBitrate = this[OPUS_BITRATE],
            aacBitrate = this[AAC_BITRATE],
            recordingLimit = this[RECORDING_LIMIT],
            playReports = this[PLAY_REPORTS],
            icecastDirectory = this[ICECAST_DIRECTORY],
            icecastUpdate = this[ICECAST_UPDATE],
            icecastWifiOnly = this[ICECAST_WIFI_ONLY],
            bufferBeforePlaying = this[BUFFER_BEFORE_PLAYING],
            keepTrying = this[KEEP_TRYING_KEY],
            songArtwork = this[SONG_ARTWORK],
            songArtworkWifiOnly = this[SONG_ARTWORK_WIFI_ONLY],
            cast = this[CAST],
            castThroughPhone = this[CAST_THROUGH_PHONE],
            castFormat = this[CAST_FORMAT],
            castAacBitrate = this[CAST_AAC_BITRATE],
            castOpusBitrate = this[CAST_OPUS_BITRATE],
            sleepTimerMinutes = this[SLEEP_TIMER_MINUTES_KEY],
        )

    private fun MutablePreferences.write(stored: StoredSettings) {
        set(THEME, stored.theme)
        set(WALLPAPER_COLOURS, stored.wallpaperColours)
        set(MODE, stored.mode)
        set(PURE_BLACK, stored.pureBlack)
        set(COUNTRY, stored.country)
        set(FAVOURITES_SORT, stored.favouritesSort)
        set(FAVOURITES_VIEW, stored.favouritesView)
        set(HISTORY, stored.history)
        set(RECORDING, stored.recording)
        set(CONTINUE_AFTER_PAUSE, stored.continueAfterPause)
        set(ALARMS, stored.alarms)
        set(ALARMS_TAB, stored.alarmsTab)
        set(ALARM_SNOOZE_MINUTES, stored.alarmSnoozeMinutes)
        set(ALARM_SNOOZE_LIMIT, stored.alarmSnoozeLimit)
        set(ALARM_RISE_SECONDS, stored.alarmRiseSeconds)
        set(ALARM_PLAY_MINUTES, stored.alarmPlayMinutes)
        set(ALARM_VIBRATE, stored.alarmVibrate)
        set(START_PAGE, stored.startPage)
        set(KEEP_HISTORY, stored.keepHistory)
        set(KEEP_RECORDINGS, stored.keepRecordings)
        set(RECORDING_PLACE, stored.recordingPlace)
        set(RECORDING_FOLDER, stored.recordingFolder)
        set(RECORDING_FORMAT, stored.recordingFormat)
        set(CONVERTED_FORMAT, stored.convertedFormat)
        set(OPUS_BITRATE, stored.opusBitrate)
        set(AAC_BITRATE, stored.aacBitrate)
        set(RECORDING_LIMIT, stored.recordingLimit)
        set(PLAY_REPORTS, stored.playReports)
        set(ICECAST_DIRECTORY, stored.icecastDirectory)
        set(ICECAST_UPDATE, stored.icecastUpdate)
        set(ICECAST_WIFI_ONLY, stored.icecastWifiOnly)
        set(BUFFER_BEFORE_PLAYING, stored.bufferBeforePlaying)
        set(KEEP_TRYING_KEY, stored.keepTrying)
        set(SONG_ARTWORK, stored.songArtwork)
        set(SONG_ARTWORK_WIFI_ONLY, stored.songArtworkWifiOnly)
        set(CAST, stored.cast)
        set(CAST_THROUGH_PHONE, stored.castThroughPhone)
        set(CAST_FORMAT, stored.castFormat)
        set(CAST_AAC_BITRATE, stored.castAacBitrate)
        set(CAST_OPUS_BITRATE, stored.castOpusBitrate)
        set(SLEEP_TIMER_MINUTES_KEY, stored.sleepTimerMinutes)
    }

    private fun <T> MutablePreferences.set(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else this[key] = value
    }

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val WALLPAPER_COLOURS = booleanPreferencesKey("wallpaper_colours")
        val MODE = stringPreferencesKey("mode")
        val PURE_BLACK = booleanPreferencesKey("pure_black")
        val COUNTRY = stringPreferencesKey("country")
        val FAVOURITES_SORT = stringPreferencesKey("favourites_sort")
        val FAVOURITES_VIEW = stringPreferencesKey("favourites_view")
        val HISTORY = booleanPreferencesKey("history")
        val RECORDING = booleanPreferencesKey("recording")
        val CONTINUE_AFTER_PAUSE = booleanPreferencesKey("continue_after_pause")
        val ALARMS = booleanPreferencesKey("alarms")
        val ALARMS_TAB = booleanPreferencesKey("alarms_tab")
        val ALARM_SNOOZE_MINUTES = intPreferencesKey("alarm_snooze_minutes")
        val ALARM_SNOOZE_LIMIT = intPreferencesKey("alarm_snooze_limit")
        val ALARM_RISE_SECONDS = intPreferencesKey("alarm_rise_seconds")
        val ALARM_PLAY_MINUTES = intPreferencesKey("alarm_play_minutes")
        val ALARM_VIBRATE = booleanPreferencesKey("alarm_vibrate")
        val START_PAGE = stringPreferencesKey("start_page")
        val KEEP_HISTORY = stringPreferencesKey("keep_history")
        val KEEP_RECORDINGS = stringPreferencesKey("keep_recordings")
        val RECORDING_PLACE = stringPreferencesKey("recording_place")
        val RECORDING_FOLDER = stringPreferencesKey("recording_folder")
        val RECORDING_FORMAT = stringPreferencesKey("recording_format")
        val CONVERTED_FORMAT = stringPreferencesKey("converted_format")
        val OPUS_BITRATE = intPreferencesKey("opus_bitrate")
        val AAC_BITRATE = intPreferencesKey("aac_bitrate")
        val RECORDING_LIMIT = stringPreferencesKey("recording_limit")
        val PLAY_REPORTS = booleanPreferencesKey("play_reports")
        val ICECAST_DIRECTORY = booleanPreferencesKey("icecast_directory")
        val ICECAST_UPDATE = stringPreferencesKey("icecast_update")
        val ICECAST_WIFI_ONLY = booleanPreferencesKey("icecast_wifi_only")
        val BUFFER_BEFORE_PLAYING = stringPreferencesKey("buffer_before_playing")
        val KEEP_TRYING_KEY = stringPreferencesKey("keep_trying")
        val SONG_ARTWORK = booleanPreferencesKey("song_artwork")
        val SONG_ARTWORK_WIFI_ONLY = booleanPreferencesKey("song_artwork_wifi_only")
        val CAST = booleanPreferencesKey("cast")
        val CAST_THROUGH_PHONE = booleanPreferencesKey("cast_through_phone")
        val CAST_FORMAT = stringPreferencesKey("cast_format")
        val CAST_AAC_BITRATE = intPreferencesKey("cast_aac_bitrate")
        val CAST_OPUS_BITRATE = intPreferencesKey("cast_opus_bitrate")
        val SLEEP_TIMER_MINUTES_KEY = intPreferencesKey("sleep_timer_minutes")
        val PENDING_MESSAGES = stringSetPreferencesKey(PENDING_MESSAGES_KEY)
        val DEBUG_LOG = booleanPreferencesKey("debug_log")
    }
}

/**
 * Says in the debug log which settings changed from [before] to [after], each by its storage key
 * and its new value, "none" for one not stored; for the recordings' folder only that it changed, as
 * its address holds the folder's name.
 */
private fun logChanges(before: StoredSettings, after: StoredSettings) {
    val was = Json.encodeToJsonElement(StoredSettings.serializer(), before).jsonObject
    val now = Json.encodeToJsonElement(StoredSettings.serializer(), after).jsonObject
    val changed = (was.keys + now.keys).filter { was[it] != now[it] }
    if (changed.isEmpty()) return
    val values = changed.joinToString { key ->
        if (key == "recording_folder") "$key changed"
        else "$key = ${now[key]?.jsonPrimitive?.content ?: "none"}"
    }
    DebugLog.add("settings: $values")
}

/** A value's stored string, both ways. The strings never change when code is renamed. */
private class StoredValues<T>(vararg pairs: Pair<T, String>) {
    private val toStored = pairs.toMap()
    private val fromStored = pairs.associate { (value, stored) -> stored to value }

    fun stored(value: T): String = toStored.getValue(value)

    fun parse(stored: String?): T? = fromStored[stored]
}

private val THEMES =
    StoredValues(
        Theme.Orange to "orange",
        Theme.Yellow to "yellow",
        Theme.Lime to "lime",
        Theme.Green to "green",
        Theme.Teal to "teal",
        Theme.Blue to "blue",
        Theme.Purple to "purple",
        Theme.Pink to "pink",
        Theme.Graphite to "graphite",
    )

private val MODES =
    StoredValues(Mode.System to "system", Mode.Light to "light", Mode.Dark to "dark")

private val SORTS =
    StoredValues(
        FavouritesSort.YourOrder to "your_order",
        FavouritesSort.Name to "name",
        FavouritesSort.RecentlyPlayed to "recently_played",
        FavouritesSort.RecentlyAdded to "recently_added",
    )

private val VIEWS = StoredValues(FavouritesView.List to "list", FavouritesView.Grid to "grid")

private val START_PAGES =
    StoredValues(
        StartPage.Automatic to "automatic",
        StartPage.Stations to "stations",
        StartPage.Favourites to "favourites",
        StartPage.History to "history",
        StartPage.Alarms to "alarms",
    )

private val KEEP_FOR =
    StoredValues(
        KeepFor.Forever to "forever",
        KeepFor.OneYear to "one_year",
        KeepFor.SixMonths to "six_months",
        KeepFor.ThreeMonths to "three_months",
        KeepFor.OneMonth to "one_month",
    )

private val CONVERSIONS =
    StoredValues(
        RecordingConversion.Automatic to "automatic",
        RecordingConversion.AlwaysConvert to "always_convert",
    )

private val CONVERTED =
    StoredValues(
        ConvertedFormat.Opus to "opus",
        ConvertedFormat.Aac to "aac",
        ConvertedFormat.Flac to "flac",
    )

private val CAST_FORMATS =
    StoredValues(
        CastFormat.Automatic to "automatic",
        CastFormat.Aac to "aac",
        CastFormat.Opus to "opus",
        CastFormat.Flac to "flac",
    )

private val RECORDING_LIMITS =
    StoredValues(
        RecordingLimit.SixHours to "6_hours",
        RecordingLimit.TwelveHours to "12_hours",
        RecordingLimit.TwentyFourHours to "24_hours",
        RecordingLimit.FortyEightHours to "48_hours",
        RecordingLimit.NoLimit to "no_limit",
    )

private val ICECAST_UPDATES =
    StoredValues(
        IcecastUpdate.EveryWeek to "every_week",
        IcecastUpdate.EveryTwoWeeks to "every_2_weeks",
        IcecastUpdate.EveryMonth to "every_month",
    )

private val BUFFERS =
    StoredValues(
        BufferBeforePlaying.Shorter to "shorter",
        BufferBeforePlaying.Standard to "standard",
        BufferBeforePlaying.Longer to "longer",
    )

private val KEEP_TRYING =
    StoredValues(
        KeepTrying.TwoMinutes to "2_minutes",
        KeepTrying.TenMinutes to "10_minutes",
        KeepTrying.UntilStopped to "until_stopped",
    )

private val ISO_COUNTRIES: Set<String> = Locale.getISOCountries().toSet()

/**
 * The start of every document tree of the storage's own documents provider: a folder stored that
 * does not start so, as from a hostile backup, is no folder; nor is one longer than an address may
 * be ([MAX_ADDRESS_LENGTH]).
 */
private const val STORAGE_TREES = "content://com.android.externalstorage.documents/tree/"
