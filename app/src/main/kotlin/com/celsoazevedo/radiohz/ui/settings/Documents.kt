package com.celsoazevedo.radiohz.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The documents the system file picker gives, by their content address, as Export backup and Import
 * backup open them (docs/data.md, backup). No storage permission is needed: the picker grants the
 * app the one document chosen. Calls block, so they run off the main thread.
 */
interface Documents {
    /**
     * Opens [address] for writing, emptied first, so that what is written replaces what it held;
     * throws when it cannot be opened.
     */
    fun openOutput(address: String): OutputStream

    /** Opens [address] for reading; throws when it cannot be opened. */
    fun openInput(address: String): InputStream

    /**
     * The size of [address] in bytes, 0 when it is empty, or null when its provider does not say;
     * never throws.
     */
    fun size(address: String): Long?

    /**
     * The name of [address] as its provider gives it, cleaned as untrusted text is and cut as a
     * station's name is, or null when it gives none; never throws.
     */
    fun name(address: String): String?

    /** Deletes [address] as far as its provider allows, for an export that failed; never throws. */
    fun delete(address: String)
}

/** [Documents] through Android's content resolver. */
class ContentDocuments(private val resolver: ContentResolver) : Documents {
    /**
     * Opens [address] in mode "wt", which empties it. Mode "w" alone does not: a provider gives the
     * file it holds opened for writing from its start, and a backup shorter than the one it held
     * would keep that one's end. A provider that refuses "wt" is asked for "w", and a file it gives
     * is emptied here; one that gives a pipe has nothing to empty.
     */
    override fun openOutput(address: String): OutputStream {
        val uri = Uri.parse(address)
        val truncated =
            try {
                resolver.openOutputStream(uri, "wt")
            } catch (_: FileNotFoundException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: UnsupportedOperationException) {
                null
            }
        return truncated
            ?: emptied(
                resolver.openOutputStream(uri, "w")
                    ?: throw FileNotFoundException("The provider gave no stream"),
            )
    }

    /** [stream] with no byte left in the file it writes, when it writes a file. */
    private fun emptied(stream: OutputStream): OutputStream {
        val channel = (stream as? FileOutputStream)?.channel ?: return stream
        try {
            if (channel.size() > 0) channel.truncate(0)
        } catch (e: IOException) {
            stream.close()
            throw e
        }
        return stream
    }

    override fun openInput(address: String): InputStream =
        resolver.openInputStream(Uri.parse(address))
            ?: throw FileNotFoundException("The provider gave no stream")

    override fun size(address: String): Long? =
        try {
            resolver
                .query(Uri.parse(address), arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
                ?.takeIf { it >= 0 }
        } catch (_: Exception) {
            // A provider that cannot say, or a document gone: how far an import has gone is not
            // known.
            null
        }

    override fun name(address: String): String? =
        try {
            resolver
                .query(Uri.parse(address), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }
                ?.let { cleanText(it, TextCap.StationName) }
                ?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            // A provider that cannot say, or a document gone: the file is shown without its name.
            null
        }

    override fun delete(address: String) {
        try {
            DocumentsContract.deleteDocument(resolver, Uri.parse(address))
        } catch (_: Exception) {
            // A provider that cannot delete, or a document already gone: the file stays.
        }
    }
}
