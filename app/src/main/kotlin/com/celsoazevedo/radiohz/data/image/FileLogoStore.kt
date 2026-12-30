package com.celsoazevedo.radiohz.data.image

import android.content.Context
import android.graphics.Bitmap
import coil3.Image
import coil3.ImageLoader
import coil3.asImage
import coil3.memory.MemoryCache
import coil3.toBitmap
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
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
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
import kotlinx.coroutines.launch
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

/**
 * The largest document that names a song's picture, in bytes: 16 KB (docs/data.md, caps and
 * time-outs). They are about 500 bytes.
 */
internal const val MAX_DOCUMENT_BYTES = 16L * 1024

/**
 * How many documents the store remembers the pictures of: about an hour of songs, each with a
 * document of its own.
 */
private const val DOCUMENTS_REMEMBERED = 20

/**
 * How many failures of songs' artwork and of documents the store remembers. An hour, the longest
 * one counts, holds about 15 songs; past this number, which only a stream that keeps changing the
 * address reaches, the oldest may be asked for again, at the pace [SongArtworkTurns] sets.
 */
internal const val FAILURES_REMEMBERED = 100

/** The stored logos the size limit applies to, in bytes: 100 MB. Favourites' logos do not count. */
internal const val MAX_STORE_BYTES = 100L * 1024 * 1024

/** The records read at once when looking for logos the size limit removes. */
internal const val EVICTION_PAGE = 50

/** How long a logo that failed is left before it is tried again. */
internal val RETRY_AFTER: Duration = Duration.ofDays(7)

/**
 * How long a stored logo is shown before it is fetched again, the next time it is read: as long as
 * a failure waits, so that a logo is asked for at most once in that time, whether it was got or
 * not. A station that changes its logo and keeps its address shows the new one within days, and
 * each logo costs its server one request a week at most.
 */
internal val REFRESH_AFTER: Duration = RETRY_AFTER

/**
 * How many stored logos may wait to be fetched again, or be so, at once. They are fetched one at a
 * time, which leaves the other downloads to logos not stored yet; a logo shown while this many wait
 * is fetched again a later time it shows. So a long list flung through, every logo of it old,
 * starts this many downloads and no more.
 */
internal const val MAX_REFRESHES = 50

/**
 * How long a song's artwork that failed is left before it is tried again. A song comes back within
 * hours, so a failure that passes, as over a poor connection, must not cost it its picture for
 * [RETRY_AFTER]; while an address that never works, which a station may send with every song, is
 * asked for once an hour, not once a song.
 */
internal val SONG_ARTWORK_RETRY_AFTER: Duration = Duration.ofHours(1)

/**
 * How long a document that could not be read, or named no picture, is left before it is read again.
 * Each time a song plays it has a document of its own, so a longer wait would save nothing later,
 * and only cost this play its picture.
 */
internal val DOCUMENT_RETRY_AFTER: Duration = Duration.ofMinutes(1)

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
 * itself usually takes longer. A song's artwork waits too ([SongArtworkTurns]).
 */
internal val LOGO_WAIT = 300.milliseconds

/**
 * The logo store (docs/data.md, logos): logos as WebP files named by a hash of their address, in
 * [folder], with their records in the logos table. A record's key is the station's `favicon`
 * exactly as stored, so that favourites' logos are found by comparing it with that column.
 *
 * It also gets the artwork of songs ([songArtwork]), downloaded and checked as logos are, which it
 * keeps in the image loader's memory only.
 *
 * A stored logo is given at once, and fetched again in the background once it is [REFRESH_AFTER]
 * old ([refresh]); the one stored stays when that fails.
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
    /** When songs' artwork may be asked for; a test passes one on virtual time, or no gap. */
    private val turns: SongArtworkTurns = SongArtworkTurns(),
) : LogoStore {
    /** Read only off the main thread: making the folder touches the disk. */
    private val folder by lazy { folder().apply { mkdirs() } }

    private val downloads = Semaphore(MAX_DOWNLOADS)

    /** [MAX_DECODES] decodes at a time, so at most that many decoders' memory is ever in use. */
    private val decoding = Semaphore(MAX_DECODES)
    private val disk = Mutex()

    private val logosInFlight = InFlight<ByteArray?>()

    /**
     * The addresses of the stored logos that wait to be fetched again or are. Guarded by itself.
     */
    private val refreshes = HashSet<String>()

    /** One stored logo is fetched again at a time. */
    private val refreshing = Mutex()

    private val picturesInFlight = InFlight<Bitmap?>()

    private val documentsInFlight = InFlight<HttpUrl?>()

    /**
     * The pictures that documents name, by the documents' addresses, so that a song's document is
     * read once however often its artwork is asked for.
     */
    private val namedPictures = LastOnes<HttpUrl>(DOCUMENTS_REMEMBERED)

    /** When songs' artwork and documents failed, by their addresses. */
    private val failures = LastOnes<Instant>(FAILURES_REMEMBERED)

    override val imageLoader: ImageLoader by lazy { logoImageLoader(context, this, ownLogos) }

    override val usedBytes: Flow<Long> = dao.usedBytes()

    private val clearCount = MutableStateFlow(0)

    override val clears: StateFlow<Int> = clearCount.asStateFlow()

    /**
     * The stored logo at [address], a station's `favicon`, as WebP, read at once, and fetched again
     * in the background when it is due ([isDue]); downloaded after [LOGO_WAIT] and stored first if
     * it is not stored yet. Null when the address is not a usable web address, when the logo failed
     * less than [RETRY_AFTER] ago, or when it fails now. A logo asked for [ahead] of its row is not
     * downloaded while the phone is offline: null at once.
     */
    suspend fun logo(address: String, ahead: Boolean = false): ByteArray? {
        val url = webAddressOrNull(address) ?: return null
        return withContext(dispatcher) {
            val record = dao.get(address)
            val failedAt = record?.failedAt
            if (record != null && record.bytes > 0) {
                // A record whose file is missing, or damaged (docs/data.md, damage to each store),
                // counts as not fetched: the download that follows replaces the file.
                val file = fileFor(address)
                val stored =
                    try {
                        file.readBytes().takeIf(::wholeWebp)
                    } catch (_: IOException) {
                        null
                    }
                if (stored != null) {
                    val shown = now()
                    // A used time ahead of the clock (set back since) is not recent either.
                    if (!within(record.usedAt, shown, USED_AT_RESOLUTION, inclusive = true)) {
                        dao.touch(address, shown)
                    }
                    // Android is asked whether the phone is online only for a logo that is due.
                    if (isDue(file, record) && isOnline()) refresh(address, url)
                    return@withContext stored
                }
            } else if (failedAt != null && within(failedAt, now(), RETRY_AFTER)) {
                // A failure time ahead of the clock (set back since) is past the wait.
                return@withContext null
            }
            if (ahead && !isOnline()) return@withContext null
            logosInFlight.await(address) {
                delay(LOGO_WAIT)
                fetchLogo(address, url)
            }
        }
    }

    /**
     * The picture at [address], which a station sends for the song on air, or the one the document
     * there names ([isSongArtworkDocument]), as large as it is kept. It is downloaded and checked
     * as a logo is, when its turn comes ([SongArtworkTurns]), and kept in the image loader's memory
     * only, by its own address: nothing of it is written to disk. Null when the address is not a
     * usable web address, when the picture failed less than [SONG_ARTWORK_RETRY_AFTER] ago, which
     * is remembered in memory only too, or when it fails now. One asked for [ahead] is not
     * downloaded while the phone is offline.
     */
    suspend fun songArtwork(address: String, ahead: Boolean = false): Bitmap? {
        val url = webAddressOrNull(address) ?: return null
        return withContext(dispatcher) {
            // Asked of the canonical form, so that every spelling of a document's address is one.
            val isDocument = isSongArtworkDocument(url.toString())
            val known = if (isDocument) namedPictures[url.toString()] else url
            val picture = known ?: pictureNamedAt(url, ahead) ?: return@withContext null
            val pictureAddress = picture.toString()
            val key = pictureKey(picture)
            val memory = imageLoader.memoryCache
            memory?.get(key)?.let {
                return@withContext it.image.toBitmap()
            }
            if (failedLately(pictureAddress, SONG_ARTWORK_RETRY_AFTER)) return@withContext null
            if (ahead && !isOnline()) return@withContext null
            picturesInFlight.await(pictureAddress) {
                // A picture whose document was read just now had its turn with it.
                if (known == null) turns.started() else turns.await()
                fetch(picture, { failures[pictureAddress] = now() }, decode = ::shrinkPicture)
                    ?.also {
                        memory?.set(key, MemoryCache.Value(it.asImage(shareable = true)))
                    }
            }
        }
    }

    /**
     * What [songArtwork] gives for [address] when it is in memory, at once and from any thread, or
     * null when it is not.
     */
    fun heldSongArtwork(address: String): Image? {
        val url = webAddressOrNull(address) ?: return null
        val isDocument = isSongArtworkDocument(url.toString())
        val picture = if (isDocument) namedPictures[url.toString()] else url
        return picture?.let { imageLoader.memoryCache?.get(pictureKey(it))?.image }
    }

    /** What the image loader's memory holds the picture at [address] by, as large as it is kept. */
    private fun pictureKey(address: HttpUrl) = MemoryCache.Key("picture:$address")

    /**
     * Reads which picture [document] names and remembers it. Null when it names none, cannot be
     * read, or failed either way less than [DOCUMENT_RETRY_AFTER] ago.
     */
    private suspend fun pictureNamedAt(document: HttpUrl, ahead: Boolean): HttpUrl? {
        val address = document.toString()
        if (failedLately(address, DOCUMENT_RETRY_AFTER) || ahead && !isOnline()) return null
        return documentsInFlight.await(address) {
            turns.await()
            orFailure({ failures[address] = now() }) {
                val read = downloads.withPermit { download(document, MAX_DOCUMENT_BYTES) }
                val picture = pictureNamedIn(read) ?: throw IOException("Names no picture")
                namedPictures[address] = picture
                picture
            }
        }
    }

    /** Whether the picture or document at [address] failed less than [wait] ago. */
    private fun failedLately(address: String, wait: Duration): Boolean =
        failures[address]?.let { within(it, now(), wait) } == true

    override suspend fun clear() =
        withContext(dispatcher) {
            disk.withLock {
                val gone = dao.clearable()
                dao.delete(gone)
                gone.forEach { fileFor(it.url).delete() }
                // Favourites' logos stay, so that a favourite keeps its logo offline, and are due:
                // each is fetched again the next time it shows, whatever failed before.
                for (kept in dao.stored()) {
                    fileFor(kept.url).setLastModified(0)
                    dao.setFailedAt(kept.url, null)
                }
                // Read again when next needed, rather than left as high as before.
                storedBytesAtMost = null
            }
            // The image loader would otherwise show the logos it has decoded, the deleted ones
            // included, without asking the store; favourites' logos are read again from disk. It is
            // also the only place songs' artwork is kept.
            imageLoader.memoryCache?.clear()
            namedPictures.clear()
            failures.clear()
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

    /**
     * Downloads in progress by address, each shared by the requests for it and cancelled when every
     * one of them has been. The wait before a download ([LOGO_WAIT]) is part of it, so that a
     * request that joins it does not wait again, the wait holds none of [downloads], and a download
     * no request waits for any more is cancelled within it. The logo client's time-out starts only
     * when the call is made, after it.
     */
    private inner class InFlight<T> {
        /** Guarded by itself. */
        private val flights = HashMap<String, Flight<T>>()

        /**
         * What the download from [address] gives: the one in progress, or [download], begun now.
         */
        suspend fun await(address: String, download: suspend () -> T): T {
            val flight =
                synchronized(flights) {
                    flights
                        .getOrPut(address) {
                            Flight(scope.async(dispatcher, CoroutineStart.LAZY) { download() })
                        }
                        .apply { waiters++ }
                }
            try {
                return flight.download.await()
            } finally {
                synchronized(flights) {
                    if (--flight.waiters == 0) {
                        flights.remove(address, flight)
                        flight.download.cancel()
                    }
                }
            }
        }
    }

    private class Flight<T>(val download: Deferred<T>) {
        var waiters = 0
    }

    /**
     * Whether the stored logo in [file] is to be fetched again: stored [REFRESH_AFTER] ago or more,
     * by its file's time, which the store sets ([keep]), and not failed since within [RETRY_AFTER].
     * A time ahead of the clock (set back since) is past either wait.
     */
    private fun isDue(file: File, record: LogoEntity): Boolean {
        val now = now()
        val failedAt = record.failedAt
        return !within(Instant.ofEpochMilli(file.lastModified()), now, REFRESH_AFTER) &&
            (failedAt == null || !within(failedAt, now, RETRY_AFTER))
    }

    /**
     * Fetches the stored logo at [address] again in the background, unless it waits to be already
     * or [MAX_REFRESHES] do. Its server is told when the logo was stored, and may answer that it
     * has not changed since, with no picture: the logo is then stored as of now. One that comes
     * replaces the file; when it fails, the file stays and the failure is recorded, so that it is
     * tried again after [RETRY_AFTER]. Nothing waits for it: what shows is the logo stored, until
     * the logo is next read. One that Clear cache or the size limit removed meanwhile is left.
     */
    private fun refresh(address: String, url: HttpUrl) {
        synchronized(refreshes) {
            if (refreshes.size >= MAX_REFRESHES || !refreshes.add(address)) return
        }
        scope.launch(dispatcher) {
            try {
                refreshing.withLock {
                    if (dao.get(address) == null) return@withLock
                    val since = Instant.ofEpochMilli(fileFor(address).lastModified())
                    val failed: suspend () -> Unit = { dao.setFailedAt(address, now()) }
                    val webp =
                        fetch(url, failed, since) { if (it.isEmpty()) it else shrink(it) }
                            ?: return@withLock
                    withContext(NonCancellable) {
                        if (webp.isEmpty()) keepUnchanged(address)
                        else if (keep(address, webp, replacing = true)) forgetDecoded(address)
                    }
                }
            } finally {
                synchronized(refreshes) { refreshes -= address }
            }
        }
    }

    /** Notes that the logo stored at [address] is the one its server still has. */
    private suspend fun keepUnchanged(address: String) = disk.withLock {
        fileFor(address).setLastModified(now().toEpochMilli())
        dao.setFailedAt(address, null)
    }

    /**
     * Drops what the image loader has decoded of the logo at [address], for screens and for the
     * media session, so that the logo stored since is the one decoded the next time it shows.
     */
    private fun forgetDecoded(address: String) {
        val memory = imageLoader.memoryCache ?: return
        memory.keys
            .filter { it.key == logoKey(address) || isArtworkOf(it.key, address) }
            .forEach(memory::remove)
    }

    private suspend fun fetchLogo(address: String, url: HttpUrl): ByteArray? {
        val failed: suspend () -> Unit = {
            dao.upsert(LogoEntity(address, bytes = 0, usedAt = now(), failedAt = now()))
        }
        val webp = fetch(url, failed, decode = shrink) ?: return null
        withContext(NonCancellable) { keep(address, webp) }
        return webp
    }

    /**
     * Downloads the image at [url] and gives what [decode] makes of it; else as [orFailure]. With
     * [since], [decode] is given no bytes when the server says that the image has not changed.
     */
    private suspend fun <T : Any> fetch(
        url: HttpUrl,
        onFailure: suspend () -> Unit,
        since: Instant? = null,
        decode: (ByteArray) -> T,
    ): T? =
        orFailure(onFailure) {
            downloads.withPermit {
                val download = download(url, MAX_LOGO_BYTES, since)
                decoding.withPermit { decode(download) }
            }
        }

    /** What [download] gives, or null when it fails, noted with [onFailure] unless offline. */
    private suspend fun <T : Any> orFailure(
        onFailure: suspend () -> Unit,
        download: suspend () -> T,
    ): T? =
        try {
            download()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (isOnline()) withContext(NonCancellable) { onFailure() }
            null
        }

    /**
     * Reads the body, with the cap of [maxBytes] while reading. Runs the call asynchronously so
     * that cancelling the coroutine cancels the call, which a blocking read would not notice. The
     * server's content type is ignored: the decoding decides what the bytes are, or
     * [pictureNamedIn] for a document.
     */
    private suspend fun download(url: HttpUrl, maxBytes: Long, since: Instant? = null): ByteArray {
        val request = Request.Builder().url(url)
        // The server may then answer 304, Not Modified, with no body (RFC 9110, 13.1.3).
        if (since != null) request.header("If-Modified-Since", HTTP_DATE.format(since))
        return client.fetch(request.build()) { read(it, maxBytes) }
    }

    /** The body of [response], or no bytes when it says that what was asked for has not changed. */
    private fun read(response: Response, maxBytes: Long): ByteArray {
        if (response.code == HTTP_NOT_MODIFIED) return ByteArray(0)
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        if (response.body.contentLength() > maxBytes) throw TooLargeException(maxBytes)
        return response.body.source().capped(maxBytes).readByteArray()
    }

    /**
     * Writes the file whole before renaming it into place, so a process that dies mid-write leaves
     * only a temporary file, which the start-up pass removes; then evicts. The file's time is when
     * the logo was stored, by the store's clock ([isDue]). With [replacing], the logo takes the
     * place of the one stored, and is not kept when none is stored any more, as after Clear cache.
     * Returns whether it was kept.
     */
    private suspend fun keep(address: String, webp: ByteArray, replacing: Boolean = false) =
        disk.withLock {
            val replaced = dao.get(address)?.bytes ?: 0
            if (replacing && replaced == 0L) return@withLock false
            val file = fileFor(address)
            writeWhole(file, webp)
            file.setLastModified(now().toEpochMilli())
            dao.upsert(LogoEntity(address, webp.size.toLong(), usedAt = now(), failedAt = null))
            evict(webp.size - replaced)
            true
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

/** A time as HTTP writes it (RFC 9110, 5.6.7): "Sun, 06 Nov 1994 08:49:37 GMT". */
private val HTTP_DATE: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        .withZone(ZoneOffset.UTC)

/** The status of an answer that what was asked for has not changed since the time given. */
private const val HTTP_NOT_MODIFIED = 304

/** The last [size] values put in, by address. Safe to use from any thread. */
private class LastOnes<T : Any>(private val size: Int) {
    /** Oldest first. Guarded by itself. */
    private val values = LinkedHashMap<String, T>()

    operator fun get(address: String): T? = synchronized(values) { values[address] }

    operator fun set(address: String, value: T) =
        synchronized(values) {
            // Removed first, so that one put in again is the newest.
            values.remove(address)
            values[address] = value
            if (values.size > size) values.remove(values.keys.first())
        }

    fun clear() = synchronized(values) { values.clear() }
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
