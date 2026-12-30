package com.celsoazevedo.radiohz.data

import android.content.Context
import android.database.sqlite.SQLiteBindOrColumnIndexOutOfRangeException
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatatypeMismatchException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteMisuseException
import android.os.Build
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import com.celsoazevedo.radiohz.data.api.IcecastList
import com.celsoazevedo.radiohz.data.api.RadioBrowserApi
import com.celsoazevedo.radiohz.data.api.ServerDns
import com.celsoazevedo.radiohz.data.api.ServerList
import com.celsoazevedo.radiohz.data.db.DamagedDatabase
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.image.LogoGraph
import com.celsoazevedo.radiohz.data.image.LogoRepository
import com.celsoazevedo.radiohz.data.image.OWN_LOGOS_FOLDER
import com.celsoazevedo.radiohz.data.image.OwnLogos
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Builds the data layer: the database, the HTTP client factory, the repositories and the logo
 * store. The data code fills this file in, the logo code fills in LogoGraph. Creating the graph
 * reads neither the disk nor the network on the calling thread. It starts the disk-only start-up
 * work in the background (ending sessions left in progress, deleting history older than Keep
 * history keeps, pruning old lists, removing the temporary files of exports a process ended
 * part-way, removing the logos from the phone that no station uses); work that uses the network
 * waits for [onAppOpened] (docs/architecture.md, start-up work).
 *
 * @constructor For the emulator tests only (docs/testing.md, whole-app emulator tests): the test
 *   gives the [database], the client factory [httpClients], the API client made from it
 *   ([apiClient], which trusts the local server's certificate), the DNS that finds radio-browser's
 *   servers ([serverDns]) and the port they listen on ([apiPort]). The app builds the graph from a
 *   [Context]; main code never calls this constructor (GraphSeamRuleTest). [databaseReset] is where
 *   the database records a reset; the app gives the one its database was built with.
 */
class DataGraph
internal constructor(
    context: Context,
    private val database: RadioHzDatabase,
    /** Used by the logo store and the player. */
    val httpClients: HttpClientFactory,
    private val apiClient: (HttpClientFactory) -> OkHttpClient,
    private val serverDns: ServerDns,
    private val apiPort: Int,
    /** Whether the database was reset, until the user has been told. */
    val databaseReset: DatabaseReset = StoredDatabaseReset(context),
) {
    /** The app's data graph: its database file, the system's DNS, radio-browser on port 443. */
    constructor(context: Context) : this(context, StoredDatabaseReset(context))

    /** The app's data graph, its database recording each reset in [reset]. */
    private constructor(
        context: Context,
        reset: StoredDatabaseReset,
    ) : this(
        context,
        RadioHzDatabase.build(context, reset::record),
        HttpClientFactory(context),
        HttpClientFactory::apiClient,
        ServerDns.SYSTEM,
        443,
        reset,
    )

    /**
     * Where background work runs: refreshes, play reports, start-up work, the settings store, and
     * the logo store's start-up work and downloads. A failure of storage ends only the work it
     * stopped ([StorageFailures]).
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + StorageFailures)

    private val now: () -> Instant = Instant::now

    /**
     * The logos of stations the user added that are images from the phone, in the files folder,
     * which device transfer copies with the database.
     */
    private val ownLogos = OwnLogos({ File(context.filesDir, OWN_LOGOS_FOLDER) })

    private val logoGraph = LogoGraph(context, database, httpClients, scope, ownLogos)

    /**
     * The ID of the station in use, or null: the one the player has loaded or, from before its row
     * is read, one chosen; the player sets it before it reads the station's row. Clear cache and
     * pruning old lists never delete this station's row, which nothing else may refer to yet
     * (docs/data.md, the station copy).
     */
    @Volatile var stationInUse: String? = null

    private val gate = RefreshGate(RoomIcecastRepository.keptBackOffs(database.referenceDao()), now)

    /**
     * The process's one watch of the network, from the first list kept fresh or the player's start.
     */
    private val defaultNetwork by lazy { DefaultNetwork(context) }

    /**
     * Whether the phone is online. The lists are checked again when it comes back (docs/data.md,
     * refreshing), and the player waits while it is offline (docs/playback.md, live behaviour).
     */
    internal val online by lazy { defaultNetwork.online }

    /**
     * The phone's default network while it is online, null while it is not: the player opens its
     * connection again when it changes (docs/playback.md, live behaviour).
     */
    internal val network by lazy { defaultNetwork.network }

    /**
     * Whether the phone's network is not metered, or without one, the last it had was not: what
     * Only on Wi-Fi asks for songs' artwork (docs/playback.md, song artwork).
     */
    internal val unmetered by lazy { defaultNetwork.unmetered }

    private val servers by lazy { ServerList(database.referenceDao(), serverDns, now) }

    private val api by lazy {
        RadioBrowserApi(
            client = apiClient(httpClients),
            servers = servers,
            // Android's own answer, not [online]'s, which can be behind it.
            isOnline = { isOnline(context) },
            port = apiPort,
        )
    }

    private val stationLists by lazy { StationLists(database, api, gate, now) { stationInUse } }

    /** Built at once: building it starts ending the sessions a killed app left in progress. */
    private val historyRepository =
        RoomHistoryRepository(database, scope, { stationLists.deleteSearches() }) { stationInUse }

    /** Where export and import make their temporary files: a folder of their own in the cache. */
    private val transferFolder = { File(context.cacheDir, "backup_transfer") }

    private val favouriteRepository by lazy {
        RoomFavouriteRepository(database, api, { stationInUse }, now)
    }

    /**
     * A damaged file, as a device transfer can leave, is replaced by the defaults, and the user
     * told once.
     */
    private val settingsStore =
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { replacedSettings() },
            scope = scope,
        ) {
            context.preferencesDataStoreFile(SETTINGS_STORE)
        }

    private val playReports by lazy {
        PlayReports(
            database,
            api,
            gate,
            on = settings.settings.map { it.playReports },
            // Android's own answer, not [online]'s, which can be behind it.
            isOnline = { isOnline(context) },
            now,
        )
    }

    val stations: StationRepository by lazy {
        RoomStationRepository(database, api, stationLists, gate, playReports, scope, online)
    }

    val references: ReferenceRepository
        get() = referenceRepository

    private val referenceRepository by lazy {
        RoomReferenceRepository(database, api, gate, now, scope, online)
    }

    val favourites: FavouriteRepository
        get() = favouriteRepository

    val history: HistoryRepository
        get() = historyRepository

    val ownStations: OwnStationRepository by lazy {
        RoomOwnStationRepository(database, ownLogos, now, stationInUse = { stationInUse })
    }

    /** The user's edits of stations from radio-browser and the Icecast directory. */
    val stationEdits: StationEditRepository by lazy { RoomStationEditRepository(database) }

    /** The whole index, for the recorder; screens get it as a [RecordingRepository]. */
    val recordings: RecordingIndex by lazy {
        RoomRecordingIndex(database, { stationInUse }) {
            File(
                context.noBackupFilesDir,
                RadioHzDatabase.FILE_NAME + DamagedDatabase.LOOK_FOR_RECORDINGS,
            )
        }
    }

    val settings: SettingsRepository by lazy {
        DataStoreSettingsRepository(
            store = settingsStore,
            wallpaperAvailable = wallpaperAvailable(),
            automaticCountry = { phoneCountry(context) },
        )
    }

    /** The user's alarms. */
    val alarms: AlarmRepository by lazy {
        RoomAlarmRepository(database, { stationInUse }, now)
    }

    /** The Icecast directory's list, downloaded only while the app's window is on screen. */
    val icecast: IcecastRepository
        get() = icecastRepository

    private val icecastRepository by lazy {
        RoomIcecastRepository(
            database,
            // Android's own answer, not [online]'s, which can be behind it.
            IcecastList(httpClients.icecastClient(), isOnline = { isOnline(context) }),
            gate,
            settings.settings,
            online,
            defaultNetwork.onlineUnmetered,
            scope,
            now,
        )
    }

    val backup: BackupRepository by lazy {
        JsonBackupRepository(
            database,
            settings,
            historyRepository::endSessionsInProgress,
            transferFolder,
            ownLogos,
            now = now,
        )
    }

    val cache: CacheRepository by lazy {
        RoomCacheRepository(stationLists, referenceRepository, servers, { icecastRepository }) {
            logoGraph.logos
        }
    }

    val logos: LogoRepository
        get() = logoGraph.logos

    private val opened = AtomicBoolean(false)

    /** The favourites re-check of this process, once the app's screen was opened. */
    @Volatile private var recheck: Job? = null

    init {
        // The debug log keeps its lines while its switch is on, and its file goes when it is off.
        // It goes on again first from its file, off the main thread, before the settings are read.
        scope.launch {
            val debugLog = debugLogFile(context)
            DebugLog.resume(debugLog)
            settings.debugLog.readAgainAfterStorageFailures().collect {
                DebugLog.keep(it, debugLog)
            }
        }
        scope.launch { playReports.clearWhileOff() }
    }

    private val startUpWork =
        listOf(
            // History first, so that the stations only the history deleted referred to go too.
            scope.launch {
                deleteHistoryNotKept()
                stationLists.pruneOldLists()
            },
            scope.launch { removeTransferLeftovers(transferFolder()) },
            scope.launch { keepOnlyUsedOwnLogos() },
        )

    /**
     * Removes the logos from the phone that no station the user added and no edit of the user's
     * uses, read after the database is open, and so after any rescue of it, which the open makes
     * before it returns (docs/data.md, a damaged database).
     */
    private suspend fun keepOnlyUsedOwnLogos() =
        ownLogos.keepOnly(database.stationDao().keptFavicons())

    /**
     * Keep history (docs/data.md, retention): deletes the sessions and tracks older than it keeps,
     * whether History is on or off. A storage failure leaves them for the next start.
     */
    private suspend fun deleteHistoryNotKept() {
        try {
            settings.settings.first().keepHistory.cutoff(PhoneClock)?.let {
                historyRepository.deleteOlderThan(it)
            }
        } catch (e: Exception) {
            // Storage failed the database or the settings: the next start tries again.
            if (!isStorageFailure(e)) throw e
            logStorageFailure(e)
        }
    }

    /**
     * Returns once the start-up work that building the graph starts has ended: pruning old lists
     * with the stations nothing needs, removing an export's leftovers and the logos from the phone
     * that no station uses, deleting history older than Keep history keeps, ending the sessions
     * left in progress and forgetting logos whose files are missing. For tests only, which write
     * rows themselves and would otherwise have that work delete or change them (docs/testing.md).
     */
    internal suspend fun awaitStartUpWork() {
        startUpWork.joinAll()
        historyRepository.awaitStartUpWork()
        logoGraph.awaitStartUpWork()
    }

    /**
     * Called when the app's screen is first opened in this process, never merely because the
     * process started: another app can start it by connecting to the playback service. Starts the
     * start-up work that uses the network (the favourites re-check), without blocking. Calling it
     * again does nothing.
     */
    fun onAppOpened() {
        if (opened.compareAndSet(false, true)) {
            recheck = scope.launch { favouriteRepository.recheck() }
        }
    }

    /**
     * Called each time the app's screen comes to the front: sends the play reports if they are due
     * (docs/data.md, play reports), without blocking. They wait for the favourites re-check, so
     * that the two never take both of the requests allowed at once from a list the user waits for.
     */
    fun onAppShown() {
        scope.launch {
            recheck?.join()
            playReports.sendIfDue()
        }
    }

    /**
     * Cancels the background work started in this graph's scope (start-up work, refreshes, play
     * reports, the settings store, the logo store's work) and returns once it has all ended; the
     * graph is unusable after. For tests only, which end a graph before the next one starts
     * (GraphSeamRuleTest).
     */
    internal suspend fun stopBackgroundWork() = scope.coroutineContext.job.cancelAndJoin()

    companion object {
        /**
         * The settings DataStore's name: its file is `files/datastore/settings.preferences_pb`,
         * which the device-transfer rules in res/xml include.
         */
        const val SETTINGS_STORE = "settings"
    }
}

/**
 * Whether [failure] is one of the device's storage, not a mistake in the code (docs/data.md, damage
 * to each store): any I/O error, and any of SQLite's but the mistakes. SQLite's storage failures
 * are damage it finds (a page, or a file that is not a database), a full disk, a disk I/O error,
 * and a database that cannot be opened, or opened to write, is read-only, locked or out of memory;
 * Android gives some of these as a plain [SQLiteException], as a database it cannot open to write.
 * The mistakes are a constraint broken, a value of the wrong type or an argument out of range, SQL
 * misused, and SQL that names a table or column that is not there or is not SQL. A transaction that
 * ends with "cannot rollback - no transaction is active", an `SQLITE_ERROR`, is a storage failure:
 * SQLite rolls a transaction back by itself only after a full disk, an I/O error, an interrupt or
 * too little memory, and the failure of ending it then hides that first one (Room's
 * `withTransaction`).
 */
fun isStorageFailure(failure: Throwable): Boolean =
    when (failure) {
        is IOException -> true
        is SQLiteConstraintException,
        is SQLiteMisuseException,
        is SQLiteDatatypeMismatchException,
        is SQLiteBindOrColumnIndexOutOfRangeException -> false
        is SQLiteException ->
            ROLLED_BACK_BY_SQLITE in failure.message.orEmpty() ||
                SQL_MISTAKES.none { it in failure.message.orEmpty() }
        else -> false
    }

/** What SQLite says when a transaction it already rolled back by itself is ended. */
private const val ROLLED_BACK_BY_SQLITE = "cannot rollback - no transaction is active"

/**
 * What the messages of SQLite's errors in the SQL itself hold: SQLite's code for them, and its
 * words, which a failure made without the code has.
 */
private val SQL_MISTAKES = listOf("SQLITE_ERROR", "no such table", "no such column", "syntax error")

/**
 * What background work does when the phone's storage fails it (docs/data.md, damage to each store):
 * a storage failure ([isStorageFailure]) ends only the work it stopped, which the next start,
 * refresh or write tries again, and the app goes on; it is logged as a warning, with its class.
 * Anything else is thrown on, which passes it unchanged to the handling of an uncaught failure
 * (kotlinx.coroutines, `handleCoroutineException`), so that a mistake in the code still ends the
 * app, and fails a test.
 */
val StorageFailures = CoroutineExceptionHandler { _, failure ->
    if (!isStorageFailure(failure)) throw failure
    logStorageFailure(failure)
}

/** Logs [failure], a storage failure the app goes on after, as a warning with its class. */
fun logStorageFailure(failure: Throwable) {
    Log.w(LOG_TAG, "A storage failure ended a piece of work: ${failure.javaClass.name}", failure)
}

/**
 * This flow, which a storage failure does not end: it is read again after [STORAGE_RETRY], and what
 * was read before stands until then. For the settings the player and the recorder follow, which
 * nothing else would read again in the process's life.
 */
fun <T> Flow<T>.readAgainAfterStorageFailures(): Flow<T> = retryWhen { failure, _ ->
    if (!isStorageFailure(failure)) return@retryWhen false
    logStorageFailure(failure)
    delay(STORAGE_RETRY)
    true
}

/** How long after a storage failure a flow the player follows is read again. */
val STORAGE_RETRY = 10.seconds

private const val LOG_TAG = "RadioHz"

/** Whether the phone has wallpaper colours, which Appearance can use: Android 12 and later. */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
fun wallpaperAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * The phone's clock, in the time zone the phone is set to when it is read.
 * `Clock.systemDefaultZone()` keeps the zone of the moment it was made, which a process that lives
 * for days, as the playback service keeps it, would show times and name recordings in after a
 * change of time zone.
 */
object PhoneClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = system(zone)

    override fun instant(): Instant = Instant.now()

    override fun millis(): Long = System.currentTimeMillis()
}
