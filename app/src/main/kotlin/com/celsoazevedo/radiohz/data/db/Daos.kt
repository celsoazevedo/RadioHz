package com.celsoazevedo.radiohz.data.db

import androidx.paging.PagingSource
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomWarnings
import androidx.room.Upsert
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/*
 * One DAO per area, declared here so that RadioHzDatabase never needs to change when queries are
 * added. Each is filled in by the code that owns its area. The SQL of every query a screen reads,
 * and of every query that runs over a whole table, is a constant here, so the query-plan tests run
 * exactly the SQL the DAO runs: each must use an index and read one page or a bounded set.
 */

/** Stations, cached lists and their rows. */
@Dao
interface StationDao {
    /** Writes each station in place: inserts it, or updates the row that has its ID. */
    @Upsert suspend fun upsert(stations: List<StationEntity>)

    /**
     * Writes [station] only if no row has its ID; an existing row is left as it is. Gives the new
     * row's rowid, or -1 when a row had the ID.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(station: StationEntity): Long

    /** The station [id] as shown, with the user's edit ([SHOWN]). */
    @Query("SELECT $SHOWN FROM stations s $EDITS WHERE s.id = :id")
    fun station(id: String): Flow<StationEntity?>

    /**
     * The station [id] as its source has it, without the user's edit: for what the source's values
     * decide, and for writes.
     */
    @Query("SELECT * FROM stations WHERE id = :id")
    suspend fun stationEntity(id: String): StationEntity?

    /** The station [id] as its source has it, with the user's edit of it, at once and on change. */
    @Query(EDITED_STATION) fun editedStation(id: String): Flow<EditedStationRow?>

    /** The user's edit of the station [stationId], or null. */
    @Query("SELECT * FROM station_edits WHERE station_id = :stationId")
    suspend fun edit(stationId: String): StationEditEntity?

    /** Writes [edit] in place of any edit of its station. */
    @Upsert suspend fun upsertEdit(edit: StationEditEntity)

    @Query("DELETE FROM station_edits WHERE station_id = :stationId")
    suspend fun deleteEdit(stationId: String)

    /** Those of [ids] whose stored station is saved, not radio-browser's. */
    @Query(
        "SELECT id FROM stations WHERE id IN (:ids) " +
            "AND source != '${StoredSource.RADIO_BROWSER}'",
    )
    suspend fun savedAmong(ids: List<String>): List<String>

    /**
     * The stations a search looks through on the phone, each with its source's name and the user's
     * ([SEARCHED_STATIONS]).
     */
    @Query(SEARCHED_STATIONS) fun searchedStations(): Flow<List<SearchedStation>>

    /** The stations the user added, by name ([OWN_STATIONS]). */
    @Query(OWN_STATIONS) fun ownStations(): Flow<List<StationEntity>>

    /**
     * The `favicon` of every station the user added and of every edit that has one, for the logos
     * from the phone they keep ([KEPT_FAVICONS]).
     */
    @Query(KEPT_FAVICONS) suspend fun keptFavicons(): List<String>

    /**
     * The stations the user added and the favourites, other than [except], that play from [address]
     * ([OWN_OR_FAVOURITE_AT]).
     */
    @Query(OWN_OR_FAVOURITE_AT)
    suspend fun ownOrFavouriteAt(address: String, except: String?): List<StationEntity>

    /** Deletes the station [id] if the user added it. */
    @Query("DELETE FROM stations WHERE id = :id AND source = '${StoredSource.OWN}'")
    suspend fun deleteOwn(id: String)

    @Query("SELECT * FROM lists WHERE `key` = :key") suspend fun list(key: String): ListEntity?

    @Query("SELECT * FROM lists WHERE `key` = :key") fun listFlow(key: String): Flow<ListEntity?>

    @Insert suspend fun insertList(list: ListEntity): Long

    @Query("UPDATE lists SET fetched_at = :at, next_offset = :nextOffset WHERE id = :id")
    suspend fun setFetched(id: Long, at: Instant, nextOffset: Int?)

    @Query("UPDATE lists SET next_offset = :nextOffset WHERE id = :id")
    suspend fun setNextOffset(id: Long, nextOffset: Int?)

    /** Sets when the list was opened to [at], unless the one stored is from [since] to [at]. */
    @Query(
        "UPDATE lists SET opened_at = :at " +
            "WHERE `key` = :key AND (opened_at < :since OR opened_at > :at)",
    )
    suspend fun setOpened(key: String, at: Instant, since: Instant)

    @Query("DELETE FROM list_entries WHERE list_id = :listId")
    suspend fun deleteEntries(listId: Long)

    /** Adds rows to a list; a station already in the list is skipped (the unique index). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntries(entries: List<ListEntryEntity>)

    @Query("SELECT MAX(position) FROM list_entries WHERE list_id = :listId")
    suspend fun lastPosition(listId: Long): Int?

    /** Whether the list [key] has a row of the station [id]. */
    @Query(IN_LIST) suspend fun inList(key: String, id: String): Boolean

    @Query(LIST_STATIONS) fun listStations(key: String): PagingSource<Int, StationEntity>

    @Query("$LIST_STATIONS LIMIT :limit")
    fun firstStations(key: String, limit: Int): Flow<List<StationEntity>>

    /**
     * A search's rows: the saved stations [saved] that match it, in the order of [order], their IDs
     * joined, then the stations of the search's cached list, then the Icecast entries whose names
     * hold [words], a query of the text index ([SEARCH_STATIONS]). [firstPageFailed]: whether
     * radio-browser's first page of the search, with no list stored, could not be fetched.
     */
    @Suppress(RoomWarnings.QUERY_MISMATCH)
    @Query(SEARCH_STATIONS)
    fun searchStations(
        key: String,
        saved: List<String>,
        order: String,
        words: String,
        firstPageFailed: Boolean,
    ): PagingSource<Int, StationEntity>

    /**
     * Copies the Icecast entry whose station ID is [id] into the stations, as an Icecast station,
     * unless a station has that ID already ([COPY_ICECAST_ENTRY]). Does nothing when no entry has
     * it.
     */
    @Query(COPY_ICECAST_ENTRY) suspend fun copyIcecastEntry(id: String)

    /** Deletes the lists not opened from [since] to [at]: opened before, or ahead of [at]. */
    @Query("DELETE FROM lists WHERE opened_at < :since OR opened_at > :at")
    suspend fun deleteListsNotOpened(since: Instant, at: Instant)

    /** As [deleteListsNotOpened], for the lists only a search asks for ([SEARCHES]). */
    @Query("DELETE FROM lists WHERE $SEARCHES AND (opened_at < :since OR opened_at > :at)")
    suspend fun deleteSearchesNotOpened(since: Instant, at: Instant)

    @Query("DELETE FROM lists") suspend fun deleteLists()

    /** Deletes the lists only a search asks for ([SEARCHES]). */
    @Query("DELETE FROM lists WHERE $SEARCHES") suspend fun deleteSearches()

    @Query(DELETE_UNUSED_STATIONS) suspend fun deleteUnusedStations(spare: String?)

    /**
     * Deletes the station [id] if nothing refers to it, as [deleteUnusedStations] would, sparing
     * [spare] as it does.
     */
    @Query(DELETE_STATION_IF_UNUSED) suspend fun deleteIfUnused(id: String, spare: String?)

    companion object {
        /**
         * The lists only a search asks for, by their key (`storedKey`, whose fixed order of names
         * this reads): one with a name, which comes first; with the sort by name; or with two or
         * more filters, which shows as a language or a genre after another name, since a filter's
         * own list starts with it. A search with one filter, sorted by popularity, asks what that
         * filter's own list asks, and shares it. Names and values are encoded, so no value holds
         * the `&` or `=` looked for.
         */
        const val SEARCHES =
            "(`key` LIKE 'name=%' OR `key` LIKE '%&order=name&%' " +
                "OR `key` LIKE '%&language=%' OR `key` LIKE '%&tag=%')"

        /**
         * The user's edits joined to the stations `s`, each found by its key; a station not edited
         * has none (docs/data.md, station edits). Every read of a station for display joins them
         * and reads [SHOWN], so that the edits are applied in this one place.
         */
        const val EDITS = "LEFT JOIN station_edits ed ON ed.station_id = s.id"

        /** The name of the station `s` as shown: the user's, with [EDITS], else its source's. */
        const val SHOWN_NAME = "COALESCE(ed.name, s.name)"

        /** The logo of the station `s` as shown: the user's, with [EDITS], else its source's. */
        const val SHOWN_FAVICON = "COALESCE(ed.favicon, s.favicon)"

        /**
         * Every column of the station `s` as shown, with [EDITS]: each field the user edited in
         * place of the source's, under the column's own name, so that it reads as a row of
         * `stations`. A COALESCE has no collation of its own, so a sort by the name says UNICODE,
         * as the column's is ([FavouriteDao.BY_NAME_FROM]).
         */
        const val SHOWN =
            "s.id, $SHOWN_NAME AS name, s.url, s.url_resolved, " +
                "COALESCE(ed.homepage, s.homepage) AS homepage, $SHOWN_FAVICON AS favicon, " +
                "s.tags, s.country_code, s.state, s.codec, s.bitrate, s.hls, s.source"

        /**
         * The station `:id` as its source has it, with the columns of the user's edit of it,
         * prefixed `edit_`, all null when it has none.
         */
        const val EDITED_STATION =
            "SELECT s.*, ed.station_id AS edit_station_id, ed.name AS edit_name, " +
                "ed.favicon AS edit_favicon, ed.homepage AS edit_homepage " +
                "FROM stations s $EDITS WHERE s.id = :id"

        /** A cached list's stations in order, as shown. */
        const val LIST_STATIONS =
            "SELECT $SHOWN FROM list_entries e JOIN stations s ON s.id = e.station_id $EDITS " +
                "WHERE e.list_id = (SELECT id FROM lists WHERE `key` = :key) ORDER BY e.position"

        /** Whether the list `:key` has a row of the station `:id`, found by their index. */
        const val IN_LIST =
            "SELECT EXISTS (SELECT 1 FROM list_entries WHERE list_id = (SELECT id FROM lists " +
                "WHERE `key` = :key) AND station_id = :id)"

        /**
         * The stations a search looks through on the phone (docs/data.md, search), each with its
         * source's name and the user's, or null: every saved station, found through the index on
         * `source`, and every station of radio-browser's the user gave a name, read from the edits,
         * a bounded set the user made by hand, each station found by its key.
         */
        const val SEARCHED_STATIONS =
            "SELECT s.id, s.name, ed.name AS edited_name FROM stations s $EDITS " +
                "WHERE s.source IN ('${StoredSource.OWN}', '${StoredSource.ICECAST}') " +
                "UNION ALL " +
                "SELECT s.id, s.name, ed.name FROM station_edits ed " +
                "CROSS JOIN stations s ON s.id = ed.station_id " +
                "WHERE ed.name IS NOT NULL AND s.source = '${StoredSource.RADIO_BROWSER}'"

        /**
         * The `favicon` of every station the user added and of every edit that has one: the names
         * of the logos from the phone in use, which the start-up clean-up and an import keep.
         */
        const val KEPT_FAVICONS =
            "SELECT favicon FROM stations WHERE source = '${StoredSource.OWN}' " +
                "UNION ALL SELECT favicon FROM station_edits WHERE favicon IS NOT NULL"

        /** The stations the user added, sorted by name, found through the index on `source`. */
        const val OWN_STATIONS =
            "SELECT * FROM stations WHERE source = '${StoredSource.OWN}' ORDER BY name"

        /**
         * The stations the user added and the favourites, other than `:except`, that play from
         * `:address`, as their `url` or `url_resolved`, as shown, by the name shown: a bounded set,
         * the first found through the index on `source`, the others by key from every favourite
         * (CROSS JOIN keeps that order, so the stations are never read whole).
         */
        const val OWN_OR_FAVOURITE_AT =
            "SELECT $SHOWN FROM stations s $EDITS " +
                "WHERE s.source = '${StoredSource.OWN}' AND s.id IS NOT :except " +
                "AND (s.url = :address OR s.url_resolved = :address) " +
                "UNION " +
                "SELECT $SHOWN FROM favourites f CROSS JOIN stations s ON s.id = f.station_id " +
                "$EDITS " +
                "WHERE s.id IS NOT :except AND (s.url = :address OR s.url_resolved = :address) " +
                "ORDER BY name COLLATE UNICODE"

        /**
         * The stations `s` and `m` can be heard at the same stream address: an address of one,
         * `url` or `url_resolved`, is an address of the other. An empty address is none.
         */
        private const val SAME_STREAM =
            "(m.url != '' AND m.url IN (s.url, s.url_resolved)) " +
                "OR (m.url_resolved != '' AND m.url_resolved IN (s.url, s.url_resolved))"

        /** The search's cached list. */
        private const val SEARCH_LIST = "(SELECT id FROM lists WHERE `key` = :key)"

        /**
         * The places of the Icecast entries in a search start here, after every list position (an
         * Int); SQLite's integers have 64 bits.
         */
        private const val ICECAST_PLACES = 4_294_967_296L

        /**
         * A search's rows, in one paged list (docs/data.md, search): first the saved stations
         * `:saved` that match the search, then the rows of its cached list from radio-browser in
         * order, leaving out a station already shown, by its ID or by a stream address it shares
         * with a saved one shown, then the Icecast entries whose names hold the words `:words` (the
         * text index's query), once the list holds all of radio-browser's results, or, with no list
         * stored, once its first page has failed (`:firstPageFailed`), leaving out one shown
         * already, by its ID or by its address. Each row has a place: a saved station's is below
         * every list position, in the order its ID has in `:order` (IDs are UUIDs of one length, so
         * each is found only where it is); a list row's is its position; an Icecast entry's is
         * after both, in the order of its position, by name. SQLite merges the parts in order,
         * reading the list through its key; only the saved stations and the Icecast entries that
         * match, bounded sets, are sorted. The entries a shown station plays from are found once,
         * each by the index on their address. Every row reads as shown ([SHOWN]): an Icecast entry
         * whose copy the user edited, with that edit, each edit found by its key.
         */
        const val SEARCH_STATIONS =
            "SELECT $SHOWN, instr(:order, s.id) - length(:order) - 1 AS place " +
                "FROM stations s $EDITS WHERE s.id IN (:saved) " +
                "UNION ALL " +
                "SELECT $SHOWN, e.position AS place " +
                "FROM list_entries e JOIN stations s ON s.id = e.station_id $EDITS " +
                "WHERE e.list_id = $SEARCH_LIST " +
                "AND s.id NOT IN (:saved) " +
                "AND NOT EXISTS (SELECT 1 FROM stations m WHERE m.id IN (:saved) " +
                "AND ($SAME_STREAM)) " +
                "UNION ALL " +
                "SELECT i.id, COALESCE(ed.name, i.name), i.url, '', COALESCE(ed.homepage, ''), " +
                "COALESCE(ed.favicon, ''), i.tags, '', '', i.codec, i.bitrate, 0, " +
                "'${StoredSource.ICECAST}', $ICECAST_PLACES + i.position AS place " +
                "FROM icecast_search JOIN icecast_entries i ON i.position = icecast_search.rowid " +
                "LEFT JOIN station_edits ed ON ed.station_id = i.id " +
                "WHERE icecast_search MATCH :words " +
                "AND IFNULL((SELECT next_offset IS NULL FROM lists WHERE `key` = :key), " +
                ":firstPageFailed) " +
                "AND i.id NOT IN (:saved) " +
                "AND i.id NOT IN (SELECT h.id FROM stations m JOIN icecast_entries h " +
                "ON h.url IN (m.url, m.url_resolved) WHERE m.id IN (:saved)) " +
                "AND i.id NOT IN (SELECT h.id FROM list_entries e " +
                "JOIN stations s ON s.id = e.station_id " +
                "JOIN icecast_entries h ON h.url IN (s.url, s.url_resolved) " +
                "WHERE e.list_id = $SEARCH_LIST) " +
                "ORDER BY place"

        /**
         * Copies the Icecast entry `:id`, found by its index, into the stations as an Icecast
         * station: its name, address, genre as tags, format and bitrate; every other field empty.
         */
        const val COPY_ICECAST_ENTRY =
            "INSERT OR IGNORE INTO stations (id, name, url, url_resolved, homepage, favicon, " +
                "tags, country_code, state, codec, bitrate, hls, source) " +
                "SELECT id, name, url, '', '', '', tags, '', '', codec, bitrate, 0, " +
                "'${StoredSource.ICECAST}' FROM icecast_entries WHERE id = :id"

        /**
         * No list row, favourite, session, track, recording, alarm or edit of the user's refers to
         * the station. Each check is a look-up in an index on `station_id`.
         */
        private const val UNUSED =
            "NOT EXISTS (SELECT 1 FROM list_entries WHERE station_id = stations.id) " +
                "AND NOT EXISTS (SELECT 1 FROM station_edits WHERE station_id = stations.id) " +
                "AND NOT EXISTS (SELECT 1 FROM favourites WHERE station_id = stations.id) " +
                "AND NOT EXISTS (SELECT 1 FROM sessions WHERE station_id = stations.id) " +
                "AND NOT EXISTS (SELECT 1 FROM tracks WHERE station_id = stations.id) " +
                "AND NOT EXISTS (SELECT 1 FROM recordings WHERE station_id = stations.id) " +
                "AND NOT EXISTS (SELECT 1 FROM alarms WHERE station_id = stations.id)"

        /** A station the user added is never deleted for being unused (docs/data.md, sources). */
        private const val NOT_OWN = "source != '${StoredSource.OWN}'"

        /**
         * Deletes every station that no list row, favourite, session, track, recording, alarm or
         * edit refers to, except [spare], the station the player has loaded (docs/data.md, the
         * station copy), and the stations the user added.
         */
        const val DELETE_UNUSED_STATIONS =
            "DELETE FROM stations WHERE id IS NOT :spare AND $NOT_OWN AND $UNUSED"

        /**
         * Deletes the station `:id` if nothing refers to it, unless it is `:spare` or the user
         * added it.
         */
        const val DELETE_STATION_IF_UNUSED =
            "DELETE FROM stations WHERE id = :id AND id IS NOT :spare AND $NOT_OWN AND $UNUSED"
    }
}

/** Languages, countries, servers and refresh times. */
@Dao
interface ReferenceDao {
    /** In radio-browser's order, most stations first: the order they were stored in. */
    @Query("SELECT * FROM languages ORDER BY rowid") fun languages(): Flow<List<LanguageEntity>>

    @Query("DELETE FROM languages") suspend fun deleteLanguages()

    @Insert suspend fun insertLanguages(languages: List<LanguageEntity>)

    /** In radio-browser's order, most stations first: the order they were stored in. */
    @Query("SELECT * FROM countries ORDER BY rowid") fun countries(): Flow<List<CountryEntity>>

    @Query("DELETE FROM countries") suspend fun deleteCountries()

    @Insert suspend fun insertCountries(countries: List<CountryEntity>)

    @Query("SELECT name FROM servers") suspend fun servers(): List<String>

    @Query("DELETE FROM servers") suspend fun deleteServers()

    @Insert suspend fun insertServers(servers: List<ServerEntity>)

    @Query("SELECT at FROM refresh_times WHERE name = :name")
    suspend fun refreshTime(name: String): Instant?

    @Query("SELECT at FROM refresh_times WHERE name = :name")
    fun refreshTimeFlow(name: String): Flow<Instant?>

    @Upsert suspend fun setRefreshTime(time: RefreshTimeEntity)

    @Query("DELETE FROM refresh_times WHERE name = :name")
    suspend fun deleteRefreshTime(name: String)

    @Query("SELECT * FROM refresh_failures WHERE name = :name")
    suspend fun refreshFailure(name: String): RefreshFailureEntity?

    @Upsert suspend fun setRefreshFailure(failure: RefreshFailureEntity)

    @Query("DELETE FROM refresh_failures WHERE name = :name")
    suspend fun deleteRefreshFailure(name: String)
}

/** A favourite with its station, as the Favourites page lists it. */
data class FavouriteRow(
    @Embedded val station: StationEntity,
    val position: Int,
    @ColumnInfo(name = "added_at") val addedAt: Instant,
    @ColumnInfo(name = "played_at") val playedAt: Instant?,
)

/** Favourites. */
@Dao
interface FavouriteDao {
    @Query(FAVOURITES_IN_YOUR_ORDER) fun inYourOrder(): Flow<List<FavouriteRow>>

    @Query(FAVOURITES_BY_NAME) fun byName(): Flow<List<FavouriteRow>>

    @Query(FAVOURITES_RECENTLY_PLAYED) fun recentlyPlayed(): Flow<List<FavouriteRow>>

    @Query(FAVOURITES_RECENTLY_ADDED) fun recentlyAdded(): Flow<List<FavouriteRow>>

    @Query("SELECT station_id FROM favourites") fun ids(): Flow<List<String>>

    /**
     * Stops at the first row found. One-shot, not a flow: a flow's first read also sets up Room's
     * watch of the table, which costs tens of milliseconds as the app opens.
     */
    @Query("SELECT EXISTS (SELECT 1 FROM favourites)") suspend fun any(): Boolean

    @Query("$FAVOURITE_ROWS WHERE f.station_id = :stationId")
    suspend fun favourite(stationId: String): FavouriteRow?

    @Query("SELECT station_id FROM favourites ORDER BY position")
    suspend fun idsInYourOrder(): List<String>

    /** The favourites that are radio-browser's stations, in "Your order". */
    @Query(RADIO_BROWSER_IDS_IN_YOUR_ORDER) suspend fun radioBrowserIdsInYourOrder(): List<String>

    @Query("SELECT s.id FROM $BY_NAME_FROM") suspend fun idsByName(): List<String>

    @Query("SELECT f.station_id FROM favourites f $RECENTLY_PLAYED_ORDER")
    suspend fun idsRecentlyPlayed(): List<String>

    @Query("SELECT f.station_id FROM favourites f $RECENTLY_ADDED_ORDER")
    suspend fun idsRecentlyAdded(): List<String>

    @Query("SELECT COUNT(*) FROM favourites") suspend fun count(): Int

    /**
     * Adds the stored station with [stationId] at the end of "Your order", in one statement. Does
     * nothing when it is a favourite already or the station is not stored.
     */
    @Query(
        "INSERT OR IGNORE INTO favourites (station_id, position, added_at, played_at) " +
            "SELECT id, COALESCE((SELECT MAX(position) FROM favourites) + 1, 0), :at, NULL " +
            "FROM stations WHERE id = :stationId",
    )
    suspend fun add(stationId: String, at: Instant)

    @Insert suspend fun insert(favourite: FavouriteEntity)

    @Query("DELETE FROM favourites WHERE station_id = :stationId")
    suspend fun delete(stationId: String)

    /** Moves every favourite at [from] or later by [by] places. */
    @Query("UPDATE favourites SET position = position + :by WHERE position >= :from")
    suspend fun shift(from: Int, by: Int)

    @Query("UPDATE favourites SET position = :position WHERE station_id = :stationId")
    suspend fun setPosition(stationId: String, position: Int)

    @Query("UPDATE favourites SET played_at = :at WHERE station_id = :stationId")
    suspend fun setPlayedAt(stationId: String, at: Instant)

    /** Brings each favourite's last-played time in step with the sessions left. */
    @Query(PLAYED_AT_LEFT) suspend fun keepPlayedAtOfSessionsLeft()

    /** As [keepPlayedAtOfSessionsLeft], for the favourites last played before [cutoff]. */
    @Query("$PLAYED_AT_LEFT WHERE played_at < :cutoff")
    suspend fun keepPlayedAtOfSessionsLeft(cutoff: Instant)

    /** As [keepPlayedAtOfSessionsLeft], for the favourites of the stations [stationIds]. */
    @Query("$PLAYED_AT_LEFT WHERE station_id IN (:stationIds)")
    suspend fun keepPlayedAtOfSessionsLeft(stationIds: List<String>)

    companion object {
        /**
         * Sets a favourite's last-played time to the start of its station's latest session left, or
         * to none without one, once sessions are deleted (docs/data.md, history), so that Recently
         * played keeps nothing of them. Never later than the time it had: a favourite added after
         * its station was played has none, and gets none.
         */
        const val PLAYED_AT_LEFT =
            "UPDATE favourites SET played_at = MIN(played_at, " +
                "(SELECT MAX(s.started_at) FROM sessions s " +
                "WHERE s.station_id = favourites.station_id))"

        /**
         * The favourites the re-check asks radio-browser for, in "Your order". CROSS JOIN keeps the
         * favourites, read through their order's index, as the outer table, each station looked up
         * by key, where SQLite would otherwise read the stations by source.
         */
        const val RADIO_BROWSER_IDS_IN_YOUR_ORDER =
            "SELECT f.station_id FROM favourites f CROSS JOIN stations s ON s.id = f.station_id " +
                "WHERE s.source = '${StoredSource.RADIO_BROWSER}' ORDER BY f.position"

        /** The favourites with their stations as shown. */
        const val FAVOURITE_ROWS =
            "SELECT ${StationDao.SHOWN}, f.position, f.added_at, f.played_at " +
                "FROM favourites f JOIN stations s ON s.id = f.station_id ${StationDao.EDITS}"

        const val FAVOURITES_IN_YOUR_ORDER = "$FAVOURITE_ROWS ORDER BY f.position"

        /*
         * In every other sort, favourites that tie keep their order in "Your order". Each sort
         * but Name reads its own index and sorts again only the rows that tie.
         */

        /**
         * Reads every favourite, looks its station and the user's edit of it up by key, and sorts
         * them all by the name shown in the UNICODE collation, the name column's, which the
         * COALESCE of the edited name would otherwise lose. No index can hold that order, which
         * follows the language (StationEntity); the favourites are a bounded set. CROSS JOIN keeps
         * the favourites as the outer table, which SQLite would otherwise choose by guesswork.
         */
        const val BY_NAME_FROM =
            "favourites f CROSS JOIN stations s ON s.id = f.station_id ${StationDao.EDITS} " +
                "ORDER BY ${StationDao.SHOWN_NAME} COLLATE UNICODE, f.position"

        const val FAVOURITES_BY_NAME =
            "SELECT ${StationDao.SHOWN}, f.position, f.added_at, f.played_at FROM $BY_NAME_FROM"

        /** Never played comes last: SQLite sorts null below every time. */
        const val RECENTLY_PLAYED_ORDER = "ORDER BY f.played_at DESC, f.position"

        const val FAVOURITES_RECENTLY_PLAYED = "$FAVOURITE_ROWS $RECENTLY_PLAYED_ORDER"

        const val RECENTLY_ADDED_ORDER = "ORDER BY f.added_at DESC, f.position"

        const val FAVOURITES_RECENTLY_ADDED = "$FAVOURITE_ROWS $RECENTLY_ADDED_ORDER"
    }
}

/** A session with its station and song count, as Listening and the session detail show it. */
data class SessionRow(
    @Embedded val station: StationEntity,
    @ColumnInfo(name = "session_id") val id: Long,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "sent_song_info") val sentSongInfo: Boolean,
    @ColumnInfo(name = "song_count") val songCount: Int,
)

/** A track with its station's name, as Tracks and the session detail list it. */
data class TrackRow(
    val id: Long,
    @ColumnInfo(name = "played_at") val playedAt: Instant,
    val text: String,
    val artist: String?,
    val title: String?,
    @ColumnInfo(name = "station_name") val stationName: String,
)

/** Sessions and tracks. */
@Dao
interface HistoryDao {
    @Query(SESSIONS) fun sessions(): PagingSource<Int, SessionRow>

    @Query("$SESSION_ROWS WHERE se.id = :id") fun session(id: Long): Flow<SessionRow?>

    @Query(TRACKS) fun tracks(): PagingSource<Int, TrackRow>

    @Query(STATION_TRACKS) fun stationTracks(stationId: String): PagingSource<Int, TrackRow>

    @Query(SESSION_TRACKS) fun sessionTracks(sessionId: Long): PagingSource<Int, TrackRow>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun sessionEntity(id: Long): SessionEntity?

    /** The stations of the sessions with [ids] that [deleteEndedSessions] would delete. */
    @Query("SELECT DISTINCT station_id FROM sessions WHERE id IN (:ids) AND ended_at IS NOT NULL")
    suspend fun endedSessionStations(ids: List<Long>): List<String>

    @Query(LAST_SESSION) suspend fun lastSession(stationId: String): SessionEntity?

    @Insert suspend fun insertSession(session: SessionEntity): Long

    @Query("UPDATE sessions SET ended_at = NULL, last_heard_at = :at WHERE id = :id")
    suspend fun continueSession(id: Long, at: Instant)

    /** Sets the last-heard time to [at] unless the one stored is later: it never moves back. */
    @Query("UPDATE sessions SET last_heard_at = MAX(last_heard_at, :at) WHERE id = :id")
    suspend fun setLastHeard(id: Long, at: Instant)

    @Query("UPDATE sessions SET ended_at = :at, last_heard_at = :at WHERE id = :id")
    suspend fun endSession(id: Long, at: Instant)

    @Query("DELETE FROM sessions WHERE id = :id") suspend fun deleteSession(id: Long)

    /** Sets the flag unless it is set already, so that only the first song writes it. */
    @Query("UPDATE sessions SET sent_song_info = 1 WHERE id = :id AND sent_song_info = 0")
    suspend fun markSentSongInfo(id: Long)

    @Query(LAST_TRACK) suspend fun lastTrack(stationId: String): TrackEntity?

    @Insert suspend fun insertTrack(track: TrackEntity): Long

    @Query("DELETE FROM sessions WHERE ended_at IS NOT NULL") suspend fun deleteEndedSessions()

    @Query("DELETE FROM sessions") suspend fun deleteSessions()

    @Query("DELETE FROM tracks") suspend fun deleteTracks()

    @Query("SELECT id FROM sessions WHERE ended_at IS NOT NULL")
    suspend fun endedSessionIds(): List<Long>

    @Query("SELECT id FROM tracks") suspend fun trackIds(): List<Long>

    @Query("SELECT id FROM tracks WHERE station_id = :stationId")
    suspend fun stationTrackIds(stationId: String): List<Long>

    /** Deletes the sessions with [ids] that have ended: never the one in progress. */
    @Query("DELETE FROM sessions WHERE id IN (:ids) AND ended_at IS NOT NULL")
    suspend fun deleteEndedSessions(ids: List<Long>)

    @Query("DELETE FROM tracks WHERE id IN (:ids)") suspend fun deleteTracks(ids: List<Long>)

    /** Deletes the sessions of the station [stationId]. */
    @Query("DELETE FROM sessions WHERE station_id = :stationId")
    suspend fun deleteStationSessions(stationId: String)

    /** Deletes the tracks of the station [stationId]. */
    @Query("DELETE FROM tracks WHERE station_id = :stationId")
    suspend fun deleteStationTracks(stationId: String)

    /**
     * Deletes the sessions that ended before [cutoff]: never the one in progress. A session ends
     * after it starts, so the index on the start finds them.
     */
    @Query(
        "DELETE FROM sessions WHERE started_at < :cutoff " +
            "AND ended_at IS NOT NULL AND ended_at < :cutoff",
    )
    suspend fun deleteSessionsEndedBefore(cutoff: Instant)

    @Query("DELETE FROM tracks WHERE played_at < :cutoff")
    suspend fun deleteTracksBefore(cutoff: Instant)

    /**
     * Drops the sessions in progress that would last from 0 up to [minMillis] if ended at their
     * last-heard time.
     */
    @Query(
        "DELETE FROM sessions WHERE ended_at IS NULL " +
            "AND last_heard_at - started_at BETWEEN 0 AND :minMillis - 1",
    )
    suspend fun deleteShortSessionsInProgress(minMillis: Long)

    @Query("UPDATE sessions SET ended_at = last_heard_at WHERE ended_at IS NULL")
    suspend fun endSessionsInProgressAtLastHeard()

    companion object {
        /** The sessions with their stations as shown. */
        const val SESSION_ROWS =
            "SELECT ${StationDao.SHOWN}, se.id AS session_id, se.started_at, se.ended_at, " +
                "se.sent_song_info, " +
                "(SELECT COUNT(*) FROM tracks t WHERE t.session_id = se.id) AS song_count " +
                "FROM sessions se JOIN stations s ON s.id = se.station_id ${StationDao.EDITS}"

        /** Newest first; the ID breaks ties, so pages never overlap. */
        const val SESSIONS = "$SESSION_ROWS ORDER BY se.started_at DESC, se.id DESC"

        /** The tracks with their stations' names as shown. */
        const val TRACK_ROWS =
            "SELECT t.id, t.played_at, t.text, t.artist, t.title, " +
                "${StationDao.SHOWN_NAME} AS station_name " +
                "FROM tracks t JOIN stations s ON s.id = t.station_id ${StationDao.EDITS}"

        const val NEWEST_TRACKS_FIRST = "ORDER BY t.played_at DESC, t.id DESC"

        const val TRACKS = "$TRACK_ROWS $NEWEST_TRACKS_FIRST"

        const val STATION_TRACKS =
            "$TRACK_ROWS WHERE t.station_id = :stationId $NEWEST_TRACKS_FIRST"

        const val SESSION_TRACKS =
            "$TRACK_ROWS WHERE t.session_id = :sessionId $NEWEST_TRACKS_FIRST"

        const val LAST_SESSION =
            "SELECT * FROM sessions WHERE station_id = :stationId " +
                "ORDER BY started_at DESC, id DESC LIMIT 1"

        const val LAST_TRACK =
            "SELECT * FROM tracks WHERE station_id = :stationId " +
                "ORDER BY played_at DESC, id DESC LIMIT 1"
    }
}

/** A recording with its station. */
data class RecordingRow(
    @Embedded val station: StationEntity,
    @ColumnInfo(name = "recording_id") val id: Long,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    val format: String,
    val uri: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "in_progress") val inProgress: Boolean,
    val place: String,
    val volume: String,
    @ColumnInfo(name = "converted_from") val convertedFrom: String?,
)

/** A station's ID and name. */
data class StationName(val id: String, val name: String)

/**
 * A station as its source has it, with the user's [edit] of it, or null when it has none
 * ([StationDao.EDITED_STATION]).
 */
data class EditedStationRow(
    @Embedded val station: StationEntity,
    @Embedded(prefix = "edit_") val edit: StationEditEntity?,
)

/**
 * A station a search looks through on the phone: its [id], its source's [name] and the name the
 * user gave it, or null ([StationDao.SEARCHED_STATIONS]).
 */
data class SearchedStation(
    val id: String,
    val name: String,
    @ColumnInfo(name = "edited_name") val editedName: String?,
)

/** The recordings index. */
@Dao
interface RecordingDao {
    @Query(RECORDINGS) fun recordings(): Flow<List<RecordingRow>>

    @Insert suspend fun insert(recording: RecordingEntity): Long

    @Query(
        "UPDATE recordings SET duration_ms = :durationMs, size_bytes = :sizeBytes, " +
            "uri = :uri, file_name = :fileName, in_progress = :inProgress WHERE id = :id",
    )
    suspend fun update(
        id: Long,
        durationMs: Long,
        sizeBytes: Long,
        uri: String,
        fileName: String,
        inProgress: Boolean,
    )

    @Query("DELETE FROM recordings WHERE id = :id") suspend fun delete(id: Long)

    /** The station of the recording [id], or null if there is no such recording. */
    @Query("SELECT station_id FROM recordings WHERE id = :id")
    suspend fun stationId(id: Long): String?

    /** Removes the recordings of the station [stationId] from the index; their files stay. */
    @Query("DELETE FROM recordings WHERE station_id = :stationId")
    suspend fun deleteStationRecordings(stationId: String)

    /**
     * Every stored station's ID with its source's name and, after them, with the name the user gave
     * it, which a recording made since is named by: for the stations of recordings found again
     * after the index was replaced; read only then, when few are stored.
     */
    @Query(
        "SELECT id, name FROM stations " +
            "UNION ALL SELECT station_id, name FROM station_edits WHERE name IS NOT NULL",
    )
    suspend fun stationNames(): List<StationName>

    /**
     * What the recorder has learned of every station's recordings: read whole, once, as the
     * recorder is built.
     */
    @Query(CONVERSIONS) suspend fun conversions(): List<StationConversionEntity>

    /** Writes [conversion] in place of what was kept for its station. */
    @Upsert suspend fun upsertConversion(conversion: StationConversionEntity)

    /**
     * Deletes what was kept of the station with [stationId]'s converted recordings: only for a
     * station the user added, deleted, whose ID never comes back.
     */
    @Query("DELETE FROM station_conversions WHERE station_id = :stationId")
    suspend fun deleteConversion(stationId: String)

    /** Deletes what the recorder has learned of every station's recordings. */
    @Query("DELETE FROM station_conversions") suspend fun clearConversions()

    companion object {
        /** The recordings, newest first, with their stations as shown. */
        const val RECORDINGS =
            "SELECT ${StationDao.SHOWN}, r.id AS recording_id, r.started_at, r.duration_ms, " +
                "r.size_bytes, r.format, r.uri, r.file_name, r.in_progress, r.place, r.volume, " +
                "r.converted_from " +
                "FROM recordings r JOIN stations s ON s.id = r.station_id ${StationDao.EDITS} " +
                "ORDER BY r.started_at DESC, r.id DESC"

        const val CONVERSIONS = "SELECT * FROM station_conversions"
    }
}

/** An alarm with its station, as the Alarms page lists it. */
data class AlarmRow(
    @Embedded(prefix = "alarm_") val alarm: AlarmEntity,
    @Embedded val station: StationEntity,
)

/** The user's alarms. */
@Dao
interface AlarmDao {
    @Query(ALARMS) fun alarms(): Flow<List<AlarmRow>>

    @Query("$ALARM_ROWS WHERE a.id = :id") suspend fun alarm(id: Long): AlarmRow?

    /** The alarm the user saved or turned on last. */
    @Query("SELECT * FROM alarms ORDER BY saved_at DESC, id DESC LIMIT 1")
    suspend fun savedLast(): AlarmEntity?

    /**
     * Writes [alarm] in place of the one with its ID, or as a new one when there is none. Gives the
     * new row's ID, or -1 when it replaced one.
     */
    @Upsert suspend fun upsert(alarm: AlarmEntity): Long

    /** Adds [alarm] with its ID; a row that has the ID is left as it is. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertIfAbsent(alarm: AlarmEntity)

    /** Turns the alarms [ids] on, which counts as saving them [now], or off. */
    @Query(
        "UPDATE alarms SET is_on = :on, snoozed_until = NULL, snoozes = 0, " +
            "saved_at = CASE WHEN :on THEN :now ELSE saved_at END WHERE id IN (:ids)",
    )
    suspend fun setOn(ids: List<Long>, on: Boolean, now: Instant)

    /**
     * The alarm [id] rings again at [until], one snooze more counted, unless it was turned off, or
     * saved or turned on since [savedAt]. Gives the number of rows changed.
     */
    @Query(
        "UPDATE alarms SET snoozed_until = :until, snoozes = snoozes + 1 " +
            "WHERE id = :id AND is_on AND saved_at = :savedAt",
    )
    suspend fun setSnoozed(id: Long, savedAt: Instant, until: Instant): Int

    /**
     * Ends the snooze of the alarm [id] and their count, and turns it off when it has no days,
     * unless it is off, or was saved or turned on since [savedAt]. Gives the number of rows
     * changed.
     */
    @Query(
        "UPDATE alarms SET is_on = (days != 0), snoozed_until = NULL, snoozes = 0 " +
            "WHERE id = :id AND is_on AND saved_at = :savedAt",
    )
    suspend fun setRung(id: Long, savedAt: Instant): Int

    @Query("DELETE FROM alarms WHERE id = :id") suspend fun delete(id: Long)

    /** Deletes the alarms of the station [stationId]. */
    @Query("DELETE FROM alarms WHERE station_id = :stationId")
    suspend fun deleteStationAlarms(stationId: String)

    companion object {
        /**
         * The alarms with their stations as shown. CROSS JOIN keeps the alarms, a few the user
         * made, as the outer table, each station looked up by key, where SQLite could otherwise
         * read every station and look for its alarms.
         */
        const val ALARM_ROWS =
            "SELECT a.id AS alarm_id, a.station_id AS alarm_station_id, a.hour AS alarm_hour, " +
                "a.minute AS alarm_minute, a.days AS alarm_days, a.is_on AS alarm_is_on, " +
                "a.rise_seconds AS alarm_rise_seconds, " +
                "a.snooze_minutes AS alarm_snooze_minutes, " +
                "a.snooze_limit AS alarm_snooze_limit, a.play_minutes AS alarm_play_minutes, " +
                "a.vibrate AS alarm_vibrate, a.snoozed_until AS alarm_snoozed_until, " +
                "a.snoozes AS alarm_snoozes, a.saved_at AS alarm_saved_at, ${StationDao.SHOWN} " +
                "FROM alarms a CROSS JOIN stations s ON s.id = a.station_id ${StationDao.EDITS}"

        /** By time of day, then in the order they were added. */
        const val ALARMS = "$ALARM_ROWS ORDER BY a.hour, a.minute, a.id"
    }
}

/** The plays to report (docs/data.md, play reports). */
@Dao
interface PlayReportDao {
    /**
     * In the order of the stations' IDs, which tells nothing of when each was played, a station's
     * waiting one before its ready one.
     */
    @Query("SELECT * FROM play_reports ORDER BY station_id, ready")
    suspend fun reports(): List<PlayReportEntity>

    /** Leaves a report that is there already, of the same station and state, as it is. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(report: PlayReportEntity)

    /**
     * Makes every report that waits ready, and returns how many did. It takes the place of a ready
     * one of the same station, were there one: a turn comes only once none is left.
     */
    @Query("UPDATE OR REPLACE play_reports SET ready = 1 WHERE NOT ready")
    suspend fun makeReady(): Int

    /** Deletes the station's ready report, and returns how many went: 0 when it has none. */
    @Query("DELETE FROM play_reports WHERE station_id = :stationId AND ready")
    suspend fun deleteReady(stationId: String): Int

    @Query("DELETE FROM play_reports") suspend fun deleteAll()
}

/** The Icecast directory's list (docs/data.md, the Icecast directory). */
@Dao
interface IcecastDao {
    @Query("DELETE FROM icecast_entries") suspend fun deleteEntries()

    @Insert suspend fun insertEntries(entries: List<IcecastEntryEntity>)

    /** Whether any entry is stored. */
    @Query("SELECT EXISTS (SELECT 1 FROM icecast_entries)") suspend fun hasEntries(): Boolean

    /**
     * Gives each Icecast copy whose stream address the list still has the entry's name, format and
     * bitrate ([REFRESH_COPIES]).
     */
    @Query(REFRESH_COPIES) suspend fun refreshCopies()

    companion object {
        /** The entry with the copy's ID, which its stream address made, found by its index. */
        private const val ENTRY = "FROM icecast_entries e WHERE e.id = stations.id"

        /**
         * The Icecast copies, found through the index on the stations' source, each with an entry
         * of the same ID, found by its index.
         */
        const val REFRESH_COPIES =
            "UPDATE stations SET name = (SELECT e.name $ENTRY), " +
                "codec = (SELECT e.codec $ENTRY), bitrate = (SELECT e.bitrate $ENTRY) " +
                "WHERE source = '${StoredSource.ICECAST}' AND EXISTS (SELECT 1 $ENTRY)"
    }
}
