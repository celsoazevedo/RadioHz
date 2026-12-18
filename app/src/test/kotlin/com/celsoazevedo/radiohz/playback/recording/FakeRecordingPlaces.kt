package com.celsoazevedo.radiohz.playback.recording

import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.RecordingStorage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The places recordings go to, in [folder]: the phone's media store, [phone], always there, and the
 * other places a test adds with [add], each on a storage volume of its own that the test can take
 * out and put back ([takeOut], [putBack]). A chosen folder is taken while it is a document tree of
 * the storage's provider, as the phone's places take only those; [released] holds what
 * [releaseFolders] kept.
 */
internal class FakeRecordingPlaces(private val folder: File) : RecordingPlaces {
    /** A place a test added: its files and the volume they are on. */
    private class Other(val files: FakeRecordingFiles, val volume: String)

    val phone = FakeRecordingFiles(File(folder, PHONE_VOLUME).apply { mkdirs() })

    private val others = ConcurrentHashMap<RecordingPlace, Other>()

    /** The volumes that can be reached now. */
    private val mounted = ConcurrentHashMap.newKeySet<String>().apply { add(PHONE_VOLUME) }

    /** What each call of [releaseFolders] was told to keep, in order. */
    val released = CopyOnWriteArrayList<Collection<String>>()

    /**
     * Adds [place] on the storage [volume], mounted; a folder's documents are renamed as they are
     * published. Returns its files.
     */
    fun add(place: RecordingPlace, volume: String): FakeRecordingFiles {
        val prefix =
            if (place == RecordingPlace.Folder) "$FOLDER_TREE/document/"
            else "content://media/$volume/audio/media/"
        val files =
            FakeRecordingFiles(
                File(folder, volume).apply { mkdirs() },
                prefix,
                renames = place == RecordingPlace.Folder,
            )
        others[place] = Other(files, volume)
        mounted += volume
        return files
    }

    /** Takes out the storage of [place]: its files can no longer be reached. */
    fun takeOut(place: RecordingPlace) {
        val other = checkNotNull(others[place])
        mounted -= other.volume
        other.files.takeOut()
    }

    /** Puts back the storage of [place], with its files as they were. */
    fun putBack(place: RecordingPlace) {
        val other = checkNotNull(others[place])
        other.files.putBack()
        mounted += other.volume
    }

    override fun target(settings: Settings): Target {
        val place = settings.recordingPlace
        if (place == RecordingPlace.Phone) return Target(phone, place, PHONE_VOLUME)
        val other = others[place]?.takeIf { it.volume in mounted }
        return if (other != null) Target(other.files, place, other.volume)
        else Target(phone, RecordingPlace.Phone, PHONE_VOLUME, missing = place)
    }

    override fun filesOf(uri: String): RecordingFiles =
        others.values.firstOrNull { it.files.holds(uri) }?.files ?: phone

    override fun volumes(): Set<String> = mounted.toSet()

    override fun storage(settings: Settings): RecordingStorage {
        val target = target(settings)
        val reached = target.missing == null
        return RecordingStorage(
            place = settings.recordingPlace,
            folderName = if (settings.recordingPlace == RecordingPlace.Folder) "Mine" else null,
            available = reached,
            freeBytes = if (reached) target.files.freeSpaceBytes() else null,
            volumes = volumes(),
            sdCard = others[RecordingPlace.SdCard]?.volume?.let { it in mounted } == true,
            usbDrive = others[RecordingPlace.UsbDrive]?.volume?.let { it in mounted } == true,
            folderDocument = null,
        )
    }

    override fun takeFolder(tree: String): Boolean = tree.startsWith(STORAGE_TREES)

    override fun releaseFolders(kept: Collection<String>) {
        released += kept
    }

    override fun recordingFiles(): List<FoundFile> =
        phone.found(RecordingPlace.Phone, PHONE_VOLUME) +
            others.flatMap { (place, other) -> other.files.found(place, other.volume) }

    companion object {
        /** The start of every document tree of the storage's provider. */
        const val STORAGE_TREES = "content://com.android.externalstorage.documents/tree/"

        /** The folder chosen in tests. */
        const val FOLDER_TREE = "${STORAGE_TREES}primary%3AMusic%2FMine"
    }
}
