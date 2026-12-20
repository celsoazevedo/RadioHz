package com.celsoazevedo.radiohz.playback.recording

import android.os.ParcelFileDescriptor
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * The recordings' files of one place in [folder], standing in for Android's media store, which
 * Robolectric does not have, or with [renames] for a chosen folder's documents provider. Each entry
 * has an address starting with [prefix] and is hidden until published. It behaves as Android 11 and
 * later do where they differ from Android 10: a name that clashes gets a number when it is
 * published. With [renames], publishing gives the file a new address, as renaming a document does.
 * A test can refuse new entries ([refuseCreate]), make files read-only ([readOnly]), fail to
 * publish ([refusePublish]), hold up the writer ([openGate]), fail the next opens
 * ([opensToRefuse]), delete a file as another app would ([deleteFromOutside]), plant a file left by
 * a killed app ([putPending]), take the storage out ([takeOut]), set [freeSpace] and count how
 * often it is read ([freeSpaceReads]).
 */
internal class FakeRecordingFiles(
    private val folder: File,
    private val prefix: String = PHONE_PREFIX,
    private val renames: Boolean = false,
) : RecordingFiles {
    private class Entry(val mimeType: String, @Volatile var name: String, val file: String) {
        @Volatile var pending = true
    }

    private val entries = ConcurrentHashMap<String, Entry>()
    private val nextId = AtomicLong(1)

    /** The descriptors opened, which [takeOut] closes. */
    private val opened = CopyOnWriteArrayList<ParcelFileDescriptor>()

    @Volatile var freeSpace = 41_000_000_000L

    val freeSpaceReads = AtomicInteger()

    /** Whether new entries are refused, as when the media store cannot make one. */
    @Volatile var refuseCreate = false

    /** Whether files open read-only, so that writing fails. */
    @Volatile var readOnly = false

    /** Whether publishing fails although the file is there. */
    @Volatile var refusePublish = false

    /** While set, opening a file waits for it, as a writer held up by slow storage would. */
    @Volatile var openGate: CountDownLatch? = null

    /** How many of the next opens fail, as when a file just made cannot be opened. */
    val opensToRefuse = AtomicInteger()

    /** Whether the storage is out ([takeOut]): nothing can be opened, made or found. */
    @Volatile
    var out = false
        private set

    /** The address of every entry ever made, in order. */
    val created: List<String>
        get() = entries.entries.sortedBy { it.value.file.toLong() }.map { it.key }

    /** Whether [uri] is an address of this place's. */
    fun holds(uri: String): Boolean = uri.startsWith(prefix)

    override fun create(name: String, mimeType: String): StoredFile? {
        if (refuseCreate || out) return null
        val id = nextId.getAndIncrement().toString()
        val uri = prefix + id
        File(folder, id).createNewFile()
        entries[uri] = Entry(mimeType, name, id)
        return StoredFile(uri, name)
    }

    override fun open(uri: String): ParcelFileDescriptor? {
        openGate?.await()
        if (out || opensToRefuse.getAndUpdate { maxOf(it - 1, 0) } > 0) return null
        val file = fileOf(uri)?.takeIf { it.exists() } ?: return null
        val mode =
            if (readOnly) ParcelFileDescriptor.MODE_READ_ONLY
            else ParcelFileDescriptor.MODE_READ_WRITE
        return ParcelFileDescriptor.open(file, mode).also { opened += it }
    }

    override fun publish(uri: String): StoredFile? {
        val entry = entries[uri] ?: return null
        if (!exists(uri)) return null
        if (refusePublish) throw IOException("Not published")
        if (!entry.pending) return StoredFile(uri, entry.name)
        val others = entries.filterKeys { it != uri }.values.filter { !it.pending }
        val names = others.map { it.name }.toSet()
        val base = entry.name.substringBeforeLast('.')
        val extension = entry.name.substringAfterLast('.')
        var n = 0
        while (entry.name in names) entry.name = "$base (${++n}).$extension"
        entry.pending = false
        if (!renames) return StoredFile(uri, entry.name)
        val renamed = "$prefix${entry.file}-${entry.name}"
        entries.remove(uri)
        entries[renamed] = entry
        return StoredFile(renamed, entry.name)
    }

    override fun exists(uri: String): Boolean = !out && fileOf(uri)?.exists() == true

    override fun delete(uri: String) {
        if (out) return
        fileOf(uri)?.delete()
        entries.remove(uri)
    }

    override fun freeSpaceBytes(): Long {
        freeSpaceReads.incrementAndGet()
        return freeSpace
    }

    /**
     * Every file here that can be reached, as the place lists it: its address, its name, and
     * whether it is still pending.
     */
    fun found(place: RecordingPlace, volume: String): List<FoundFile> =
        if (out) emptyList()
        else
            entries.map { (uri, entry) ->
                FoundFile(uri, entry.name, entry.pending, place, volume, this)
            }

    /** The bytes of the file at [uri]. */
    fun bytes(uri: String): ByteArray = checkNotNull(fileOf(uri)).readBytes()

    fun isPending(uri: String): Boolean = checkNotNull(entries[uri]).pending

    fun mimeType(uri: String): String = checkNotNull(entries[uri]).mimeType

    fun name(uri: String): String = checkNotNull(entries[uri]).name

    /** Deletes the file at [uri] behind the app's back; its entry stays, as on Android 10. */
    fun deleteFromOutside(uri: String) {
        checkNotNull(fileOf(uri)).delete()
    }

    /** Plants a pending file named [name] holding [bytes], as a killed app leaves one. */
    fun putPending(name: String, bytes: ByteArray, mimeType: String): String {
        val created = checkNotNull(create(name, mimeType))
        checkNotNull(fileOf(created.uri)).writeBytes(bytes)
        return created.uri
    }

    /**
     * Takes the storage out, as an SD card taken out of the phone: the files open now can no longer
     * be written, and none can be opened, made or found, until it is [putBack]. The files stay.
     */
    fun takeOut() {
        out = true
        opened.forEach { it.close() }
        opened.clear()
    }

    /** Puts the storage back, with its files as they were. */
    fun putBack() {
        out = false
    }

    private fun fileOf(uri: String): File? = entries[uri]?.let { File(folder, it.file) }

    companion object {
        /** The address of the phone's media store entries, before each entry's number. */
        const val PHONE_PREFIX = "content://media/external_primary/audio/media/"
    }
}
