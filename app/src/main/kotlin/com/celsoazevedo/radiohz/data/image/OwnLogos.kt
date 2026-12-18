package com.celsoazevedo.radiohz.data.image

import com.celsoazevedo.radiohz.data.writeWhole
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What a station's `favicon` starts with when its logo is an image from the phone rather than a web
 * address (docs/data.md, logos of stations the user added): the SHA-256 of the logo's WebP bytes
 * follows, in hexadecimal, which names its file in [OwnLogos]. It is never an address, so nothing
 * ever fetches it, and a backup carries the image itself rather than this name.
 */
const val OWN_LOGO_PREFIX = "own-logo:"

/** Whether [favicon] names an image from the phone kept in [OwnLogos]. */
fun isOwnLogo(favicon: String): Boolean = OWN_LOGO_NAME.matches(favicon)

/**
 * The largest logo of a station the user added that is kept, in bytes: small enough that, written
 * in a backup as Base64, it stays well within the cap on one record (docs/data.md, caps and
 * time-outs: 1 MB).
 */
const val MAX_OWN_LOGO_BYTES = 512 * 1024

/**
 * The logos of the stations the user added that are images from the phone, each a WebP file in
 * [folder], named by the SHA-256 of its bytes, so that the same image is one file and no name can
 * be a path. Unlike the logo store, they are the user's data, not a cache: nothing removes them but
 * [keepOnly], with the names the stations still use.
 */
class OwnLogos(
    folder: () -> File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Read only off the main thread: making the folder touches the disk. */
    private val folder by lazy { folder().apply { mkdirs() } }

    private val disk = Mutex()

    /**
     * Keeps [webp], a logo already checked and made small, and returns the `favicon` that names it.
     * Written whole to a temporary file, then renamed into place, so a process that dies while
     * writing leaves no part of a logo under its name.
     */
    suspend fun store(webp: ByteArray): String =
        withContext(dispatcher) {
            val hash = MessageDigest.getInstance("SHA-256").digest(webp).toHexString()
            disk.withLock {
                val file = File(folder, "$hash.webp")
                if (!file.exists()) writeWhole(file, webp)
            }
            OWN_LOGO_PREFIX + hash
        }

    /** The logo [favicon] names, or null when it names none or its file cannot be read. */
    suspend fun read(favicon: String): ByteArray? {
        if (!isOwnLogo(favicon)) return null
        return withContext(dispatcher) {
            try {
                File(folder, fileName(favicon)).readBytes()
            } catch (_: IOException) {
                null
            }
        }
    }

    /**
     * Deletes every file but the logos [used] names, the `favicon`s of the stations that have one:
     * the logos of stations deleted or given another logo, images chosen for a station that was not
     * saved, and what a process left while writing.
     */
    suspend fun keepOnly(used: Collection<String>) =
        withContext(dispatcher) {
            val kept = used.filter(::isOwnLogo).mapTo(HashSet(), ::fileName)
            disk.withLock {
                folder.listFiles()?.filter { it.name !in kept }?.forEach { it.delete() }
            }
        }

    /**
     * Deletes the logos [favicons] name, as those an import that failed kept, which no station
     * names.
     */
    suspend fun delete(favicons: Collection<String>) =
        withContext(dispatcher) {
            disk.withLock {
                favicons.filter(::isOwnLogo).forEach { File(folder, fileName(it)).delete() }
            }
        }

    /** The name of the file of the logo [favicon] names. */
    private fun fileName(favicon: String) = favicon.removePrefix(OWN_LOGO_PREFIX) + ".webp"
}

private val OWN_LOGO_NAME = Regex(Regex.escape(OWN_LOGO_PREFIX) + "[0-9a-f]{64}")

/**
 * The folder of [OwnLogos] in the app's files folder, which device transfer copies with the
 * database (res/xml), since the logos are the user's data.
 */
const val OWN_LOGOS_FOLDER = "own_logos"
