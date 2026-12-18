package com.celsoazevedo.radiohz.playback.recording

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * docs/playback.md, recovery and missing files: a recording's address that now names a file the app
 * did not make, as after another app's changes or a transfer to a new phone, where the media
 * store's addresses differ. The app holds no storage permission, so the media store refuses it
 * every such file; the app takes the file as gone, and its attempt to delete it does nothing.
 */
@RunWith(AndroidJUnit4::class)
class MediaStoreFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = Robolectric.setupContentProvider(OtherAppsMedia::class.java, "media")
    private val files = MediaStoreFiles(context)
    private val uri = "content://media/external_primary/audio/media/42"

    @Test
    fun anotherAppsFileIsTakenAsGoneAndIsNotDeleted() {
        assertNull(files.open(uri))
        assertFalse(files.exists(uri))
        assertNull(files.publish(uri))
        files.delete(uri)

        assertEquals(listOf("open rw", "open r", "update", "open r", "delete"), store.calls)
    }

    /** Refuses every request, as Android's media store refuses another app's file. */
    class OtherAppsMedia : ContentProvider() {
        val calls = mutableListOf<String>()

        override fun onCreate(): Boolean = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            calls += "open $mode"
            throw SecurityException("Not this app's file")
        }

        override fun getType(uri: Uri): String? = null

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            calls += "query"
            throw SecurityException("Not this app's file")
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            calls += "delete"
            throw SecurityException("Not this app's file")
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            calls += "update"
            throw SecurityException("Not this app's file")
        }
    }
}
