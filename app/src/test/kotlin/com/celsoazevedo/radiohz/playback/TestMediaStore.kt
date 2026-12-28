package com.celsoazevedo.radiohz.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.BaseColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Stands in for Android's media store under Robolectric, at the authority `media`: it serves the
 * files the test puts in [files] by their address, and lists the sounds [listed]. Register it with
 * `Robolectric.setupContentProvider(TestMediaStore::class.java, "media")`.
 */
class TestMediaStore : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = files[uri.toString()] ?: throw FileNotFoundException("No item at $uri")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? =
        MatrixCursor(checkNotNull(projection)).apply {
            listed.forEach { id ->
                addRow(projection.map { if (it == BaseColumns._ID) id else "Sound $id" })
            }
        }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        /** The files served, by media store address. */
        val files = mutableMapOf<String, File>()

        /** The IDs of the sounds a query gives, in order. */
        var listed = emptyList<Long>()
    }
}
