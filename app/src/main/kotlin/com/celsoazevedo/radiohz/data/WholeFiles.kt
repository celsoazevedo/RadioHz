package com.celsoazevedo.radiohz.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Writes [bytes] whole to [file]: to a temporary file beside it, synced to the disk, then renamed
 * into place, so that a full disk, a loss of power or a process that dies while writing never
 * leaves [file] empty or cut short. A write that fails deletes the temporary file and throws; one a
 * process that dies leaves is for the file's owner to remove.
 */
internal fun writeWhole(file: File, bytes: ByteArray) {
    val temporary = File(file.path + TEMPORARY)
    try {
        FileOutputStream(temporary).use {
            it.write(bytes)
            it.fd.sync()
        }
        if (!temporary.renameTo(file)) throw IOException("Could not write ${file.name}")
    } catch (e: IOException) {
        temporary.delete()
        throw e
    }
}

/** What [writeWhole] adds to a file's name for the temporary file it writes first. */
internal const val TEMPORARY = ".tmp"
