package com.celsoazevedo.radiohz.testing

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.MediaStore

/**
 * A file in the shared Downloads collection, as a file picker's provider holds one, which the app
 * opens by its content address, as it opens the file the picker gives. Made with [contents] when
 * given, empty otherwise. Shared storage outlives the app's data, so the test deletes it after.
 */
class DownloadsFile(app: WholeApp, contents: ByteArray? = null) {
    private val resolver = app.application.contentResolver

    val uri: Uri =
        checkNotNull(
            resolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "RadioHz test ${System.nanoTime()}.json")
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                },
            ),
        ) {
            "The media store made no file"
        }

    init {
        if (contents != null) {
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(contents) }
        }
    }

    /** The file's bytes. */
    fun bytes(): ByteArray = checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }

    fun delete() {
        resolver.delete(uri, null, null)
    }
}

/**
 * Catches the system file picker the app opens with [action], a document action such as
 * `Intent.ACTION_CREATE_DOCUMENT`, for files of [type], and answers it as the user choosing the
 * file [chosen] gives. Stop it with [StartedActivities.stop].
 */
fun WholeApp.answerFilePicker(
    action: String,
    type: String,
    chosen: () -> DownloadsFile,
): StartedActivities =
    catchActivities(IntentFilter(action, type)) {
        Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(chosen().uri))
    }
