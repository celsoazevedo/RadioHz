package com.celsoazevedo.radiohz.ui.settings

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * docs/data.md, export: the document a backup is saved to is emptied as it is opened, so a backup
 * saved over a longer file keeps nothing of it, through a provider that opens a document as
 * Android's own storage providers do, where mode "w" writes from the start and keeps the rest, and
 * through one that refuses mode "wt". An empty document's size is 0, which tells one the picker
 * made from one that holds a backup.
 */
@RunWith(AndroidJUnit4::class)
class ContentDocumentsTest {
    @get:Rule val folder = TemporaryFolder()

    private val documents =
        ContentDocuments(ApplicationProvider.getApplicationContext<Context>().contentResolver)

    @Before
    fun providers() {
        Robolectric.setupContentProvider(FileDocuments::class.java, OPENS)
        Robolectric.setupContentProvider(FileDocuments::class.java, REFUSES)
    }

    @Test
    fun aBackupSavedOverALongerFileKeepsNothingOfIt() {
        for (authority in listOf(OPENS, REFUSES)) {
            val file = folder.newFile().apply { writeText("An older backup, ".repeat(1_000)) }
            FileDocuments.files[authority] = file

            documents.openOutput(address(authority)).use { it.write("[]".toByteArray()) }

            assertEquals(authority, "[]", file.readText())
        }
    }

    @Test
    fun anEmptyDocumentsSizeIsZero() {
        FileDocuments.files[OPENS] = folder.newFile()

        assertEquals(0L, documents.size(address(OPENS)))
        FileDocuments.files.getValue(OPENS).writeText("[]")
        assertEquals(2L, documents.size(address(OPENS)))
    }

    private fun address(authority: String) = "content://$authority/document"

    /**
     * One document for each authority, the file in [files], opened in the mode asked as Android's
     * storage providers open one (`FileSystemProvider.openDocument`): "w" writes from the start of
     * the file and keeps what lies past the bytes written, and "wt" empties it. The one at
     * [REFUSES] refuses a mode that empties, as some providers do.
     */
    class FileDocuments : ContentProvider() {
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (uri.authority == REFUSES && 't' in mode) {
                throw IllegalArgumentException("Unsupported mode: $mode")
            }
            return ParcelFileDescriptor.open(
                files.getValue(checkNotNull(uri.authority)),
                ParcelFileDescriptor.parseMode(mode),
            )
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.SIZE)).apply {
                addRow(arrayOf(files.getValue(checkNotNull(uri.authority)).length()))
            }

        override fun onCreate() = true

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        companion object {
            val files = ConcurrentHashMap<String, File>()
        }
    }

    private companion object {
        const val OPENS = "com.celsoazevedo.radiohz.test.opens"
        const val REFUSES = "com.celsoazevedo.radiohz.test.refuses"
    }
}
