package com.celsoazevedo.radiohz.data.image

import android.content.Context
import coil3.ImageLoader
import com.celsoazevedo.radiohz.data.fetch
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.data.validation.capped
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.data.within
import com.celsoazevedo.radiohz.data.writeWhole
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** The largest logo download, in bytes: 5 MB (docs/data.md, caps and time-outs). */
internal const val MAX_LOGO_BYTES = 5L * 1024 * 1024

/** The stored logos the size limit applies to, in bytes: 100 MB. Favourites' logos do not count. */
internal const val MAX_STORE_BYTES = 100L * 1024 * 1024

/** The records read at once when looking for logos the size limit removes. */
internal const val EVICTION_PAGE = 50

/** How long a logo that failed is left before it is tried again. */
internal val RETRY_AFTER: Duration = Duration.ofDays(7)

/**
 * How old a logo's used time may be before showing the logo writes it again. The time only orders
 * eviction by least recent use, which starts only past [MAX_STORE_BYTES]: thousands of logos
 * gathered over weeks. At a day's resolution a logo shown today never ranks as used more than a day
 * before it was, so eviction still removes logos unseen for days first, while showing a stored logo
 * again, as when scrolling back through a list, writes nothing.
 */
internal val USED_AT_RESOLUTION: Duration = Duration.ofDays(1)

/**
 * Logos fetched at once, each from the start of its download to the end of its decoding. Each holds
 * a body of up to [MAX_LOGO_BYTES] in memory all that time, so this bounds how many bodies a long
 * list can have in memory, however many rows it asks for.
 */
internal const val MAX_DOWNLOADS = 4

/**
 * Logos decoded and shrunk at once. A decoder that builds a whole frame before scaling uses at most
 * 64 MB for the largest picture let through, so two bound that at 128 MB, while letting a list's
 * logos finish two at a time rather than one after another.
 */
internal const val MAX_DECODES = 2

/**
 * How long a logo that is not stored waits before its download starts; the logo shows empty
 * meanwhile. A row passed in a fling is on screen for less than this, so it leaves within the wait
 * and nothing is sent. A row that stays gets its logo only this much later, beside a download that
 * itself usually takes longer.
 */
internal val LOGO_WAIT = 300.milliseconds

/**
 * The logo store (docs/data.md, logos): logos as WebP files named by a hash of their address, in
 * [folder], with their records in the logos table. A record's key is the station's `favicon`
 * exactly as stored, so that favourites' logos are found by comparing it with that column.
 *
 * Downloads go through [client], the factory's logo client, which applies the address rule and the
 * time-out; the size cap is applied here, while reading. Concurrent requests for one logo share one
 * download, which is cancelled when every request for it has been. Failures are recorded only while
 * [isOnline], so being offline never holds a logo back for [RETRY_AFTER].
 *
 * Every disk change (storing a logo with the eviction after it, clearing, the start-up pass) holds
 * one lock, so the start-up pass never sees a file whose record is still being written.
 *
 * Downloads run in [scope], the data graph's, which owns them and can stop them. The disk, database
 * and download work runs on [dispatcher]; a test passes one with virtual time.
 */
internal class FileLogoStore(
    private val context: Context,
    private val dao: LogoDao,
    private val client: OkHttpClient,
    folder: () -> File,
    private val isOnline: () -> Boolean,
    private val scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** The logos of stations the user added that are images from the phone, which it shows too. */
    private val ownLogos: OwnLogos = OwnLogos({ File(context.filesDir, OWN_LOGOS_FOLDER) }),
    /** Decodes and shrinks a download ([shrinkLogo]); a test passes one it can hold. */
    private val shrink: (ByteArray) -> ByteArray = ::shrinkLogo,
) : LogoStore {
    /** Read only off the main thread: making the folder touches the disk. */
    private val folder by lazy { folder().apply { mkdirs() } }

    private val downloads = Semaphore(MAX_DOWNLOADS)

    /** [MAX_DECODES] decodes at a time, so at most that many decoders' memory is ever in use. */
    private val decoding = Semaphore(MAX_DECODES)
    private val disk = Mutex()

    /** Downloads in progress by address. Guarded by itself. */
    private val inFlight = HashMap<String, Flight>()

    override val imageLoader: ImageLoader by lazy { logoImageLoader(context, this, ownLogos) }

    override val usedBytes: Flow<Long> = dao.usedBytes()

    private val clearCount = MutableStateFlow(0)

    override val clears: StateFlow<Int> = clearCount.asStateFlow()

    /**
     * The stored logo at [address], a station's `favicon`, as WebP, read at once; downloaded after
     * [LOGO_WAIT] and stored first if it is not stored yet. Null when the address is not a usable
     * web address, when the logo failed less than [RETRY_AFTER] ago, or when it fails now. A logo
     * asked for [ahead] of its row is not downloaded while the phone is offline: null at once.
     */
    suspend fun logo(address: String, ahead: Boolean = false): ByteArray? {
        val url = webAddressOrNull(address) ?: return null
        return withContext(dispatcher) {
            val record = dao.get(address)
            val failedAt = record?.failedAt
            if (record != null && record.bytes > 0) {
                // A record whose file is missing, or damaged (docs/data.md, damage to each store),
                // counts as not fetched: the download that follows replaces the file.
                val stored =
                    try {
                        fileFor(address).readBytes().takeIf(::wholeWebp)
                    } catch (_: IOException) {
                        null
                    }
                if (stored != null) {
                    val shown = now()
                    // A used time ahead of the clock (set back since) is not recent either.
                    if (!within(record.usedAt, shown, USED_AT_RESOLUTION, inclusive = true)) {
                        dao.touch(address, shown)
                    }
                    return@withContext stored
                }
            } else if (failedAt != null && within(failedAt, now(), RETRY_AFTER)) {
                // A failure time ahead of the clock (set back since) is past the wait.
                return@withContext null
            }
            if (ahead && !isOnline()) return@withContext null
            downloadOnce(address, url)
        }
    }

    override suspend fun clear() =
        withContext(dispatcher) {
            disk.withLock {
                val gone = dao.clearable()
                dao.delete(gone)
                gone.forEach { fileFor(it.url).delete() }
                // Read again when next needed, rather than left as high as before.
                storedBytesAtMost = null
            }
            // The image loader would otherwise show the logos it has decoded, the deleted ones
            // included, without asking the store; favourites' logos are read again from disk.
            imageLoader.memoryCache?.clear()
            clearCount.update { it + 1 }
        }

    /**
     * The disk-only start-up work: removes records whose file is missing (as after a device
     * transfer), failure records past their wait, and files no record names (left by a process that
     * died while writing).
     */
    suspend fun removeMissing() =
        withContext(dispatcher) {
            disk.withLock {
                val (present, missing) = dao.stored().partition { fileFor(it.url).exists() }
                dao.delete(missing)
                val now = now()
                dao.deletePastFailures(before = now - RETRY_AFTER, now = now)
                val named = present.mapTo(HashSet()) { fileFor(it.url).name }
                folder.listFiles()?.filter { it.name !in named }?.forEach { it.delete() }
            }
        }

    private class Flight(val download: Deferred<ByteArray?>) {
        var waiters = 0
    }

    private suspend fun downloadOnce(address: String, url: HttpUrl): ByteArray? {
        val flight =
            synchronized(inFlight) {
                inFlight
                    .getOrPut(address) {
                        Flight(
                            scope.async(dispatcher, CoroutineStart.LAZY) {
                                // In the shared download, so a request that joins it does not
                                // wait again, the wait holds no download permit, and a download no
                                // request waits for any more is cancelled within it. The logo
                                // client's time-out starts only when the call is made, after it.
                                delay(LOGO_WAIT)
                                fetch(address, url)
                            },
                        )
                    }
                    .apply { waiters++ }
            }
        try {
            return flight.download.await()
        } finally {
            synchronized(inFlight) {
                if (--flight.waiters == 0) {
                    inFlight.remove(address, flight)
                    flight.download.cancel()
                }
            }
        }
    }

    private suspend fun fetch(address: String, url: HttpUrl): ByteArray? {
        val webp =
            try {
                downloads.withPermit {
                    val download = download(url)
                    decoding.withPermit { shrink(download) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isOnline()) {
                    withContext(NonCancellable) {
                        dao.upsert(LogoEntity(address, bytes = 0, usedAt = now(), failedAt = now()))
                    }
                }
                return null
            }
        withContext(NonCancellable) { keep(address, webp) }
        return webp
    }

    /**
     * Reads the body with the cap while reading. Runs the call asynchronously so that cancelling
     * the coroutine cancels the call, which a blocking read would not notice. The server's content
     * type is ignored: [shrinkLogo] decides what the bytes are.
     */
    private suspend fun download(url: HttpUrl): ByteArray = client.fetch(Request(url), ::read)

    private fun read(response: Response): ByteArray {
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        if (response.body.contentLength() > MAX_LOGO_BYTES) throw TooLargeException(MAX_LOGO_BYTES)
        return response.body.source().capped(MAX_LOGO_BYTES).readByteArray()
    }

    /**
     * Writes the file whole before renaming it into place, so a process that dies mid-write leaves
     * only a temporary file, which the start-up pass removes; then evicts.
     */
    private suspend fun keep(address: String, webp: ByteArray) = disk.withLock {
        writeWhole(fileFor(address), webp)
        dao.upsert(LogoEntity(address, webp.size.toLong(), usedAt = now(), failedAt = null))
        evict(webp.size.toLong())
    }

    /**
     * At least the bytes of every stored logo, favourites' included; null until first read. Only
     * this store writes logo records and each logo it keeps is added here, so while this is within
     * [MAX_STORE_BYTES], so are the logos the limit counts, and no record need be read to know it.
     * A removal not subtracted, or a record written over, only leaves it high. Guarded by [disk].
     */
    private var storedBytesAtMost: Long? = null

    /**
     * Removes the least recently used logos, favourites' excepted, down to [MAX_STORE_BYTES], after
     * a logo of [added] bytes was kept. Reads what may go [EVICTION_PAGE] records at a time.
     */
    private suspend fun evict(added: Long) {
        var total = storedBytesAtMost?.plus(added) ?: dao.totalBytes()
        if (total > MAX_STORE_BYTES) {
            var excess = dao.evictableBytes() - MAX_STORE_BYTES
            while (excess > 0) {
                val gone = mutableListOf<LogoEntity>()
                for (logo in dao.evictable(EVICTION_PAGE)) {
                    if (excess <= 0) break
                    gone += logo
                    excess -= logo.bytes
                }
                if (gone.isEmpty()) break
                dao.delete(gone)
                gone.forEach { fileFor(it.url).delete() }
                total -= gone.sumOf { it.bytes }
            }
        }
        storedBytesAtMost = total
    }

    /**
     * The file of the logo at [address]: a hash of it, so no address can name a path outside
     * [folder].
     */
    internal fun fileFor(address: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(address.toByteArray())
        return File(folder, hash.toHexString() + ".webp")
    }
}

/**
 * Whether [bytes] are a whole WebP file, as the store writes them: a RIFF container of the WebP
 * type whose size is the file's. A file cut short, or overwritten with other bytes, is not.
 */
internal fun wholeWebp(bytes: ByteArray): Boolean {
    if (!isWebP(bytes)) return false
    val size =
        (bytes[4].toLong() and 0xFF) or
            ((bytes[5].toLong() and 0xFF) shl 8) or
            ((bytes[6].toLong() and 0xFF) shl 16) or
            ((bytes[7].toLong() and 0xFF) shl 24)
    return size + 8 == bytes.size.toLong()
}
