package com.celsoazevedo.radiohz.playback.recording

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import java.io.File
import java.io.IOException

/**
 * One place recordings are saved to (docs/playback.md, where files go): `Music/RadioHz` on a
 * storage volume, through Android's media store ([MediaStoreFiles]), or a folder the user chose,
 * through the storage's documents provider ([DocumentTreeFiles]). Each file is known by its address
 * there. Only making a file and free space depend on the place; the other calls take any file of
 * the same kind. Every call reads or writes the disk, so none runs on the main thread.
 */
internal interface RecordingFiles {
    /**
     * Makes the file of a new recording called [name], of [mimeType], hidden from other apps until
     * it is published, or returns null if Android refuses. Android may change the name, as when it
     * clashes with another.
     */
    fun create(name: String, mimeType: String): StoredFile?

    /**
     * Opens the file at [uri] to read and write, as it is, or returns null if it is gone. The
     * caller closes it.
     */
    fun open(uri: String): ParcelFileDescriptor?

    /**
     * Publishes the file at [uri], so that other apps see it, and returns its address and the name
     * it has now. Returns null if the file is gone, as when another app deleted it. Throws
     * IOException if the file is there but cannot be published.
     */
    fun publish(uri: String): StoredFile?

    /** Whether the file at [uri] can still be opened. */
    fun exists(uri: String): Boolean

    /** Deletes the file at [uri] and its entry; does nothing if it is gone. */
    fun delete(uri: String)

    /** Free space on the storage this place is on, in bytes (docs/playback.md, free space). */
    fun freeSpaceBytes(): Long
}

/**
 * The folder recordings go to on a storage volume, `Music/RadioHz`, as the media store's relative
 * path; Recordings shows it and opens it.
 */
val RECORDINGS_FOLDER = "${Environment.DIRECTORY_MUSIC}/RadioHz"

/** A recording's file: its [uri] and the [name] Android gave it. */
internal class StoredFile(val uri: String, val name: String)

/**
 * Recordings in `Music/RadioHz` on the storage [volume], by the media store's name for it, through
 * Android's media store, which needs no storage permission for the app's own files. A recording in
 * progress is pending, which hides it from other apps' media lists until it is published.
 * [freeSpace] measures the free space on that volume.
 */
internal class MediaStoreFiles(
    context: Context,
    volume: String = MediaStore.VOLUME_EXTERNAL_PRIMARY,
    private val freeSpace: () -> Long = { primaryFreeSpaceBytes(context) },
) : RecordingFiles {
    private val resolver = context.contentResolver
    private val collection = MediaStore.Audio.Media.getContentUri(volume)

    override fun create(name: String, mimeType: String): StoredFile? {
        val values =
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, RECORDINGS_FOLDER)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        val uri = refusedAsNull { resolver.insert(collection, values) } ?: return null
        // Android 10 adds a number to a name that clashes when the entry is made.
        return StoredFile(uri.toString(), resolver.displayName(uri) ?: name)
    }

    override fun open(uri: String): ParcelFileDescriptor? = refusedAsNull {
        resolver.openFileDescriptor(uri.toUri(), "rw")
    }

    override fun publish(uri: String): StoredFile? {
        val published = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
        // Android 11 and later refuse to publish a file deleted from outside. Android 10 publishes
        // it, so the file is opened once to make sure it is there.
        val updated = refusedAsNull { resolver.update(uri.toUri(), published, null, null) }
        if (!exists(uri)) return null
        if (updated != 1) throw IOException("The media store did not publish the recording")
        // Android 11 and later add a number to a name that clashes when the file is published.
        val name =
            resolver.displayName(uri.toUri())
                ?: throw IOException("The media store did not give the name")
        return StoredFile(uri, name)
    }

    override fun exists(uri: String): Boolean =
        refusedAsNull { resolver.openFileDescriptor(uri.toUri(), "r")?.use { true } } == true

    override fun delete(uri: String) {
        refusedAsNull { resolver.delete(uri.toUri(), null, null) }
    }

    override fun freeSpaceBytes(): Long = freeSpace()
}

/**
 * Recordings in a folder the user chose with the system's folder picker, the document [tree] of the
 * storage's documents provider, on which the app holds a lasting permission (docs/playback.md,
 * where files go). A recording in progress has a hidden name, a dot before it and `.part` after it
 * ([hiddenName]), so that neither the media store nor music apps list it; publishing renames it to
 * its name, which gives it a new address. [freeSpace] measures the free space on the volume the
 * folder is on.
 */
internal class DocumentTreeFiles(
    context: Context,
    private val tree: Uri,
    private val freeSpace: () -> Long,
) : RecordingFiles {
    private val resolver = context.contentResolver

    override fun create(name: String, mimeType: String): StoredFile? {
        val uri =
            refusedAsNull {
                val folder =
                    DocumentsContract.buildDocumentUriUsingTree(
                        tree,
                        DocumentsContract.getTreeDocumentId(tree),
                    )
                // Made as bytes of no particular type, so that the provider keeps the name as it
                // is: for an audio type it would add that type's extension after `.part`.
                DocumentsContract.createDocument(resolver, folder, ANY_BYTES, hiddenName(name))
            } ?: return null
        return StoredFile(uri.toString(), name)
    }

    override fun open(uri: String): ParcelFileDescriptor? = refusedAsNull {
        resolver.openFileDescriptor(uri.toUri(), "rw")
    }

    override fun publish(uri: String): StoredFile? {
        val hidden = resolver.displayName(uri.toUri()) ?: return null
        // A file renamed before its row was brought up to date is published already.
        val name = shownName(hidden) ?: return StoredFile(uri, hidden)
        // The provider adds a number to a name that clashes, and gives the file's new address.
        val renamed =
            try {
                DocumentsContract.renameDocument(resolver, uri.toUri(), name)
            } catch (e: IOException) {
                if (!exists(uri)) return null
                throw e
            } catch (e: RuntimeException) {
                if (!exists(uri)) return null
                throw IOException("The provider did not rename the recording", e)
            }
        val address = renamed?.toString() ?: uri
        val given =
            resolver.displayName(address.toUri())
                ?: throw IOException("The provider did not give the name")
        return StoredFile(address, given)
    }

    override fun exists(uri: String): Boolean = resolver.displayName(uri.toUri()) != null

    override fun delete(uri: String) {
        refusedAsNull { DocumentsContract.deleteDocument(resolver, uri.toUri()) }
    }

    override fun freeSpaceBytes(): Long = freeSpace()

    private companion object {
        const val ANY_BYTES = "application/octet-stream"
    }
}

/** The hidden name of a recording in progress in a chosen folder: `.name.part`. */
internal fun hiddenName(name: String): String = ".$name$PART"

/** The name of a recording in progress whose hidden name is [hidden], or null if it is not one. */
internal fun shownName(hidden: String): String? =
    hidden
        .takeIf { it.length > PART.length + 1 && it.startsWith('.') && it.endsWith(PART) }
        ?.substring(1, hidden.length - PART.length)

private const val PART = ".part"

/**
 * Free space on the phone's own shared storage, in bytes: with `StatFs` on the external storage
 * directory on Android 10, and on the primary storage volume's directory from Android 11.
 */
internal fun primaryFreeSpaceBytes(context: Context): Long {
    val directory =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.getSystemService(StorageManager::class.java).primaryStorageVolume.directory
        } else {
            @Suppress("DEPRECATION") Environment.getExternalStorageDirectory()
        } ?: return 0
    return freeSpaceBytes(directory)
}

/** Free space on the storage [directory] is on, in bytes, or 0 when it cannot be read. */
internal fun freeSpaceBytes(directory: File): Long =
    refusedAsNull { StatFs(directory.path).availableBytes } ?: 0

/**
 * The name of the file or folder at [uri], as the media store or its documents provider gives it,
 * or null when it gives none or refuses.
 */
internal fun ContentResolver.displayName(uri: Uri): String? = refusedAsNull {
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
}

/**
 * Runs [block], or returns null when Android refuses. The media store and the documents provider
 * refuse with any of IOException (a missing file), SecurityException (a file the app may no longer
 * reach), IllegalArgumentException (an unknown address) and IllegalStateException (storage not
 * mounted).
 */
internal inline fun <T> refusedAsNull(block: () -> T): T? =
    try {
        block()
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }
