package com.celsoazevedo.radiohz.data.api

import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.counted
import com.celsoazevedo.radiohz.data.db.ReferenceDao
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.db.ServerEntity
import com.celsoazevedo.radiohz.data.within
import java.io.IOException
import java.net.InetAddress
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The name whose addresses are radio-browser's servers, and the fallback when none has a name. */
internal const val ALL_SERVERS = "all.api.radio-browser.info"

/** How long a found server list is kept (docs/data.md, numbers). */
internal val SERVER_LIST_KEPT: Duration = Duration.ofHours(24)

/**
 * The phone's DNS, the seam that tests replace so they never look a name up: the addresses of a
 * name, and the name of an address (a reverse look-up), or null when it has none.
 */
internal class ServerDns(
    val addressesOf: (String) -> List<InetAddress>,
    val nameOf: (InetAddress) -> String?,
) {
    companion object {
        /**
         * The system resolver. `canonicalHostName` gives back the address itself when the reverse
         * look-up finds no name; such an answer fails the name check in [findServers].
         */
        val SYSTEM =
            ServerDns(
                addressesOf = { InetAddress.getAllByName(it).toList() },
                nameOf = { it.canonicalHostName },
            )
    }
}

/**
 * Finds radio-browser's server names (docs/data.md, servers, steps 1 to 3): the first
 * [MAX_SERVER_ADDRESSES] addresses of [ALL_SERVERS] without duplicates, each turned back into its
 * name, keeping names under `.api.radio-browser.info` other than [ALL_SERVERS] itself, without
 * duplicates. A reverse look-up can answer any text, so only host names made of DNS labels are
 * kept: every request address is built on one, and OkHttp refuses any other. Returns [ALL_SERVERS]
 * alone when no name is left. Blocks on DNS; throws [IOException] when the first look-up fails, as
 * when the phone is offline.
 */
internal fun findServers(dns: ServerDns): List<String> {
    val names =
        dns.addressesOf(ALL_SERVERS)
            .distinct()
            .take(MAX_SERVER_ADDRESSES)
            .mapNotNull { address -> runCatching { dns.nameOf(address) }.getOrNull() }
            .map { it.trimEnd('.').lowercase(Locale.ROOT) }
            .filter { it.length <= MAX_HOST_NAME && SERVER_NAME.matches(it) && it != ALL_SERVERS }
            .distinct()
    return names.ifEmpty { listOf(ALL_SERVERS) }
}

/**
 * The most addresses turned back into names (docs/data.md, caps and time-outs). The reverse
 * look-ups run one after another while the server list is locked, so the size of a DNS answer must
 * not set how long requests wait. radio-browser has a handful of servers; 16 leaves room for it to
 * grow.
 */
private const val MAX_SERVER_ADDRESSES = 16

/** A name under `.api.radio-browser.info` of DNS labels: letters, digits and hyphens, 1 to 63. */
private val SERVER_NAME = Regex("""([a-z0-9-]{1,63}\.)+api\.radio-browser\.info""")

/** The longest host name DNS allows, in characters. */
private const val MAX_HOST_NAME = 253

/**
 * The server names requests go to (docs/data.md, servers, steps 4 to 6): stored with the time they
 * were found, found again after [SERVER_LIST_KEPT] or at once when every name has failed since the
 * last request that succeeded, and held in memory in a shuffled order. A request tries the current
 * name, then once the next, or the only name twice. The list in memory is found again by the same
 * rules, so a process that lives for days does not keep it. The fallback used while DNS fails is
 * replaced at the next request, which looks the names up again rather than taking the stored ones.
 */
internal class ServerList(
    private val dao: ReferenceDao,
    private val dns: ServerDns,
    private val now: () -> Instant,
    private val shuffle: (List<String>) -> List<String> = { it.shuffled() },
) {
    private val mutex = Mutex()
    private var names: List<String> = emptyList()

    /** When [names] were found; null while they are the fallback, which is never kept. */
    private var foundAt: Instant? = null
    private var current = 0

    /** The names in [names] that have failed since the last request that succeeded. */
    private val failed = mutableSetOf<String>()

    /**
     * Whether the names must be looked up through DNS, not taken from the database: every name
     * failed since the last success, and no look-up has succeeded since.
     */
    private var findAgain = false

    /** The names a request tries, in order: the current one and the next, or the only one twice. */
    suspend fun namesToTry(): List<String> = mutex.withLock {
        if (names.isNotEmpty() && failed.containsAll(names)) findAgain = true
        val found = foundAt
        if (findAgain || found == null || !within(found, now(), SERVER_LIST_KEPT)) load()
        List(2) { names[(current + it) % names.size] }
    }

    /** A request succeeded: no name has failed since. */
    suspend fun succeeded() = mutex.withLock { failed.clear() }

    /**
     * A request to [name] failed: the next name becomes the current one. When every name has failed
     * since the last success, the next request finds the list again first.
     */
    suspend fun failed(name: String) = mutex.withLock {
        val index = names.indexOf(name)
        if (index < 0) return@withLock
        failed += name
        current = (index + 1) % names.size
        if (names.size > 1) DebugLog.add("radio-browser: next server ${names[current]}")
    }

    /**
     * Forgets the names, stored and in memory, for Clear cache (docs/data.md, clear cache): the
     * next request looks them up again through DNS. A request that has its names goes on with them.
     */
    suspend fun forget() = mutex.withLock {
        dao.deleteRefreshTime(REFRESH_NAME)
        dao.deleteServers()
        names = emptyList()
        foundAt = null
        current = 0
        failed.clear()
        findAgain = false
    }

    private suspend fun load() {
        val storedAt = dao.refreshTime(REFRESH_NAME)
        val stored = dao.servers()
        val fresh = !findAgain && storedAt != null && within(storedAt, now(), SERVER_LIST_KEPT)
        if (fresh && stored.isNotEmpty()) use(stored, storedAt) else find()
    }

    /**
     * Finds the names through DNS and stores them. When DNS fails, as offline, the fallback name is
     * used for now and nothing is stored, so the names are looked for again next time; the stored
     * names are not taken back while [findAgain] holds, as every one of them failed.
     */
    private suspend fun find() {
        val found =
            try {
                withContext(Dispatchers.IO) { findServers(dns) }
            } catch (e: IOException) {
                DebugLog.add("radio-browser: servers not found: ${failureOf(e)}")
                return use(listOf(ALL_SERVERS), foundAt = null)
            }
        DebugLog.add("radio-browser: ${counted(found.size, "server", "servers")} found")
        val at = now()
        dao.deleteServers()
        dao.insertServers(found.map(::ServerEntity))
        dao.setRefreshTime(RefreshTimeEntity(REFRESH_NAME, at))
        findAgain = false
        use(found, at)
    }

    private fun use(found: List<String>, foundAt: Instant?) {
        names = shuffle(found)
        this.foundAt = foundAt
        current = 0
        failed.clear()
    }

    private companion object {
        /** The `refresh_times` row that holds when the servers were found. */
        const val REFRESH_NAME = "servers"
    }
}
