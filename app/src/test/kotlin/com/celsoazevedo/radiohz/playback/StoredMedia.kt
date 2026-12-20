package com.celsoazevedo.radiohz.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import org.robolectric.Robolectric

/**
 * The media store as far as the recorder's start-up work reads it: a recording at
 * `content://media/external_primary/audio/media/<id>` is there while its ID is in [present], and a
 * delete takes it out. Robolectric has no media store of its own, so without this every saved
 * recording's file would be gone.
 */
class StoredMedia : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri.lastPathSegment?.toLongOrNull() !in present) throw FileNotFoundException("$uri")
        val file = File.createTempFile("recording", ".aac").apply { deleteOnExit() }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        if (present.remove(uri.lastPathSegment?.toLongOrNull())) 1 else 0

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        /** The IDs of the recordings whose file is there. */
        val present: MutableSet<Long> = ConcurrentHashMap.newKeySet()

        /** Puts the media store in place, with the files of [ids] there and no other. */
        fun install(vararg ids: Long) {
            present.clear()
            present.addAll(ids.toList())
            Robolectric.setupContentProvider(StoredMedia::class.java, "media")
        }
    }
}
