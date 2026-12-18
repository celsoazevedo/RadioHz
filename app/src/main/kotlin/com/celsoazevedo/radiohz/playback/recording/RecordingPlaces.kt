package com.celsoazevedo.radiohz.playback.recording

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import androidx.core.net.toUri
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.RecordingStorage
import java.io.File
import java.util.Locale

/**
 * The places recordings can be saved to on this phone now, and which of the storage volumes
 * recordings were saved to can be reached (docs/playback.md, where files go). Every call asks
 * Android or reads the disk, so none runs on the main thread.
 */
internal interface RecordingPlaces {
    /**
     * Where a recording started now goes, with the place chosen in [settings]: there if it can be
     * reached, otherwise `Music/RadioHz` on the phone, saying what was missing.
     */
    fun target(settings: Settings): Target

    /** The files of the recording whose file is at [uri], wherever that is. */
    fun filesOf(uri: String): RecordingFiles

    /**
     * The storage volumes that can be reached now, by the media store's names for them, as each
     * recording names its own ([com.celsoazevedo.radiohz.data.model.Recording.volume]).
     */
    fun volumes(): Set<String>

    /** Where [settings] save recordings, as the screens show it, and what else is offered. */
    fun storage(settings: Settings): RecordingStorage

    /**
     * Takes a lasting permission to read and write the folder [tree] the user chose with the
     * system's folder picker, and returns true, if it is a folder of the storage's own documents
     * provider; any other, such as a cloud provider's, is refused with false.
     */
    fun takeFolder(tree: String): Boolean

    /**
     * Gives up the lasting permission on each chosen folder that holds none of the files at [kept],
     * which are recordings' addresses and the folder chosen now.
     */
    fun releaseFolders(kept: Collection<String>)

    /**
     * The files in every place recordings go that can be reached now: the app's own in
     * `Music/RadioHz` in the media store on each storage volume mounted, those still pending
     * included, and those in each chosen folder the app still holds its permission to, on a volume
     * mounted (docs/playback.md, recovery and missing files).
     */
    fun recordingFiles(): List<FoundFile>
}

/**
 * A file found in a place recordings go: its [uri], its [name], whether it is still hidden as a
 * recording in progress is ([pending]), the [place] and storage [volume] it is in, and its [files].
 */
internal class FoundFile(
    val uri: String,
    val name: String,
    val pending: Boolean,
    val place: RecordingPlace,
    val volume: String,
    val files: RecordingFiles,
)

/**
 * Where a recording goes: its [files], the [place] they are in and the storage [volume] they are
 * on. [missing] is the place chosen, when it could not be reached and the recording goes to the
 * phone instead; null otherwise.
 */
internal class Target(
    val files: RecordingFiles,
    val place: RecordingPlace,
    val volume: String,
    val missing: RecordingPlace? = null,
)

/**
 * The places on this phone (docs/playback.md, where files go). The phone's own storage and each SD
 * card or USB drive mounted are storage volumes; the media store saves to those it lists
 * (`MediaStore.getExternalVolumeNames`), and the storage's documents provider reaches each of them,
 * a chosen folder through a lasting permission.
 */
internal class PhoneRecordingPlaces(private val context: Context) : RecordingPlaces {
    private val resolver = context.contentResolver
    private val storage = context.getSystemService(StorageManager::class.java)

    /** A storage volume mounted now. */
    private class Volume(
        /** The media store's name for it. */
        val name: String,
        /** Its root's ID in the storage's documents provider. */
        val rootId: String,
        /** The phone, an SD card or a USB drive. */
        val kind: RecordingPlace,
        /** Whether the media store saves to it. */
        val inMediaStore: Boolean,
        /** A removable volume's directory, for its free space, or null if Android gives none. */
        val directory: File?,
    )

    override fun target(settings: Settings): Target {
        val place = settings.recordingPlace
        val volumes = mounted()
        val chosen =
            when (place) {
                RecordingPlace.Phone -> return phone(missing = null)
                RecordingPlace.SdCard,
                RecordingPlace.UsbDrive ->
                    volumes
                        .firstOrNull { it.kind == place && it.inMediaStore }
                        ?.let { volume ->
                            Target(
                                MediaStoreFiles(context, volume.name) { volume.freeSpace() },
                                place,
                                volume.name,
                            )
                        }
                RecordingPlace.Folder -> settings.recordingFolder?.let { folder(it, volumes) }
            }
        return chosen ?: phone(missing = place)
    }

    override fun filesOf(uri: String): RecordingFiles {
        val address = uri.toUri()
        return if (isFolderAddress(address)) {
            val tree =
                DocumentsContract.buildTreeDocumentUri(
                    SHARED_STORAGE,
                    DocumentsContract.getTreeDocumentId(address),
                )
            DocumentTreeFiles(context, tree) { 0 }
        } else {
            MediaStoreFiles(context)
        }
    }

    override fun volumes(): Set<String> = mounted().mapTo(HashSet()) { it.name }

    override fun storage(settings: Settings): RecordingStorage {
        val volumes = mounted()
        val place = settings.recordingPlace
        val folder = settings.recordingFolder?.toUri()?.takeIf { isTree(it) }
        val volume =
            when (place) {
                RecordingPlace.Phone -> volumes.firstOrNull { it.kind == RecordingPlace.Phone }
                RecordingPlace.SdCard,
                RecordingPlace.UsbDrive ->
                    volumes.firstOrNull { it.kind == place && it.inMediaStore }
                RecordingPlace.Folder ->
                    settings.recordingFolder
                        ?.let { folder(it, volumes) }
                        ?.let { target ->
                            volumes.firstOrNull { it.name == target.volume }
                        }
            }
        val treeId = folder?.let(DocumentsContract::getTreeDocumentId)
        return RecordingStorage(
            place = place,
            folderName =
                if (place == RecordingPlace.Folder && folder != null && treeId != null) {
                    folderName(folder) ?: treeId.substringAfter(':').substringAfterLast('/')
                } else {
                    null
                },
            available = volume != null,
            freeBytes = volume?.freeSpace()?.takeIf { it > 0 },
            volumes = volumes.mapTo(HashSet()) { it.name },
            sdCard = volumes.any { it.kind == RecordingPlace.SdCard && it.inMediaStore },
            usbDrive = volumes.any { it.kind == RecordingPlace.UsbDrive && it.inMediaStore },
            folderDocument =
                when {
                    place == RecordingPlace.Folder -> treeId
                    volume != null -> "${volume.rootId}:$RECORDINGS_FOLDER"
                    else -> null
                },
        )
    }

    override fun takeFolder(tree: String): Boolean {
        val uri = tree.toUri()
        if (!isTree(uri)) return false
        return refusedAsNull { resolver.takePersistableUriPermission(uri, READ_AND_WRITE) } != null
    }

    override fun releaseFolders(kept: Collection<String>) {
        val keptTrees =
            kept.mapNotNullTo(HashSet()) { address ->
                address.toUri().takeIf(::isFolderAddress)?.let(DocumentsContract::getTreeDocumentId)
            }
        resolver.persistedUriPermissions
            .map { it.uri }
            .filter { isTree(it) && DocumentsContract.getTreeDocumentId(it) !in keptTrees }
            .forEach {
                refusedAsNull { resolver.releasePersistableUriPermission(it, READ_AND_WRITE) }
            }
    }

    override fun recordingFiles(): List<FoundFile> {
        val volumes = mounted()
        return volumes.filter { it.inMediaStore }.flatMap(::mediaStoreFiles) + folderFiles(volumes)
    }

    /** The app's own files in `Music/RadioHz` on [volume], pending ones included. */
    private fun mediaStoreFiles(volume: Volume): List<FoundFile> {
        val collection = MediaStore.Audio.Media.getContentUri(volume.name)
        val columns =
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.IS_PENDING,
            )
        // The media store keeps the folder with a slash after it.
        val where = "${MediaStore.Audio.Media.RELATIVE_PATH} IN (?, ?)"
        val folders = arrayOf(RECORDINGS_FOLDER, "$RECORDINGS_FOLDER/")
        val files = MediaStoreFiles(context)
        return refusedAsNull {
            val cursor =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val query =
                        Bundle().apply {
                            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
                            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, folders)
                            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                        }
                    resolver.query(collection, columns, query, null)
                } else {
                    @Suppress("DEPRECATION")
                    resolver.query(
                        MediaStore.setIncludePending(collection),
                        columns,
                        where,
                        folders,
                        null,
                    )
                }
            cursor?.use {
                buildList {
                    while (it.moveToNext()) {
                        val uri = ContentUris.withAppendedId(collection, it.getLong(0))
                        val pending = it.getInt(2) == 1
                        add(
                            FoundFile(
                                uri.toString(),
                                it.getString(1),
                                pending,
                                volume.kind,
                                volume.name,
                                files,
                            ),
                        )
                    }
                }
            }
        }
            .orEmpty()
    }

    /**
     * The files in each chosen folder the app holds a lasting permission to read and write, on a
     * volume among [volumes]; a file in progress has its hidden name.
     */
    private fun folderFiles(volumes: List<Volume>): List<FoundFile> =
        resolver.persistedUriPermissions
            .filter { it.isReadPermission && it.isWritePermission && isTree(it.uri) }
            .flatMap { permission ->
                val tree = permission.uri
                val folderId = DocumentsContract.getTreeDocumentId(tree)
                val rootId = folderId.substringBefore(':')
                val volume =
                    volumes.firstOrNull { it.rootId.equals(rootId, ignoreCase = true) }
                        ?: return@flatMap emptyList()
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
                val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
                val files = DocumentTreeFiles(context, tree) { volume.freeSpace() }
                refusedAsNull {
                    resolver.query(children, columns, null, null, null)?.use {
                        buildList {
                            while (it.moveToNext()) {
                                val uri =
                                    DocumentsContract.buildDocumentUriUsingTree(
                                        tree,
                                        it.getString(0),
                                    )
                                val name = it.getString(1)
                                add(
                                    FoundFile(
                                        uri.toString(),
                                        name,
                                        shownName(name) != null,
                                        RecordingPlace.Folder,
                                        volume.name,
                                        files,
                                    ),
                                )
                            }
                        }
                    }
                }
                    .orEmpty()
            }

    /** `Music/RadioHz` on the phone, with [missing] the place chosen that could not be reached. */
    private fun phone(missing: RecordingPlace?): Target =
        Target(MediaStoreFiles(context), RecordingPlace.Phone, PHONE_VOLUME, missing)

    /**
     * The chosen folder at [tree], if it can be reached: the app still holds its permission, its
     * storage volume is among [volumes], and the folder is there.
     */
    private fun folder(tree: String, volumes: List<Volume>): Target? {
        val uri = tree.toUri()
        if (!isTree(uri)) return null
        val held =
            resolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }
        if (!held) return null
        val rootId = DocumentsContract.getTreeDocumentId(uri).substringBefore(':')
        val volume = volumes.firstOrNull { it.rootId.equals(rootId, ignoreCase = true) }
        if (volume == null || folderName(uri) == null) return null
        return Target(
            DocumentTreeFiles(context, uri) { volume.freeSpace() },
            RecordingPlace.Folder,
            volume.name,
        )
    }

    /** The name of the folder at [tree], as its provider gives it, or null if it is not there. */
    private fun folderName(tree: Uri): String? = refusedAsNull {
        val folder =
            DocumentsContract.buildDocumentUriUsingTree(
                tree,
                DocumentsContract.getTreeDocumentId(tree),
            )
        resolver.displayName(folder)
    }

    /**
     * The storage volumes mounted now that the app can use, the phone's own first, which is always
     * there: where Android cannot list the volumes, it is the only one.
     */
    private fun mounted(): List<Volume> {
        val names = refusedAsNull { MediaStore.getExternalVolumeNames(context) }.orEmpty()
        val removable = refusedAsNull {
            storage.storageVolumes
        }
            .orEmpty()
            .filter { it.isRemovable && !it.isPrimary && it.state == Environment.MEDIA_MOUNTED }
            .mapNotNull { volume ->
                val uuid = volume.uuid ?: return@mapNotNull null
                val name = uuid.lowercase(Locale.ROOT)
                Volume(name, uuid, kindOf(volume), name in names, directoryOf(volume))
            }
        val phone = Volume(PHONE_VOLUME, PRIMARY_ROOT, RecordingPlace.Phone, true, directory = null)
        return listOf(phone) + removable
    }

    /**
     * A USB drive where Android describes the removable [volume] as one, otherwise an SD card.
     * Android gives apps no other way to tell them apart: it describes each removable volume with
     * its own words for an SD card or a USB drive, a maker's name perhaps before them
     * (`DiskInfo.getDescription`), which are read here from its resources by name.
     */
    @SuppressLint("DiscouragedApi")
    private fun kindOf(volume: StorageVolume): RecordingPlace {
        val description = volume.getDescription(context) ?: return RecordingPlace.SdCard
        val system = Resources.getSystem()
        val usb = USB_DRIVE_STRINGS.any { name ->
            val id = system.getIdentifier(name, "string", "android")
            id != 0 && describes(system.getString(id), description)
        }
        return if (usb) RecordingPlace.UsbDrive else RecordingPlace.SdCard
    }

    /**
     * The directory of the removable [volume]: Android gives it from Android 11; on Android 10 it
     * is mounted for apps at `/storage/` and its ID.
     */
    private fun directoryOf(volume: StorageVolume): File? =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> volume.directory
            else -> volume.uuid?.let { File(ANDROID_10_MOUNTS, it) }
        }

    private fun Volume.freeSpace(): Long =
        if (kind == RecordingPlace.Phone) primaryFreeSpaceBytes(context)
        else directory?.let(::freeSpaceBytes) ?: 0

    private companion object {
        const val PRIMARY_ROOT = "primary"
        const val ANDROID_10_MOUNTS = "/storage"
        const val READ_AND_WRITE =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Android's words for a USB drive, alone and after a maker's name (`%1$s`). */
        val USB_DRIVE_STRINGS = listOf("storage_usb_drive", "storage_usb_drive_label")
    }
}

/** The documents provider of the phone's storage, which reaches every storage volume. */
internal const val SHARED_STORAGE = "com.android.externalstorage.documents"

/** Whether [uri] is a document tree of the storage's own documents provider. */
private fun isTree(uri: Uri): Boolean =
    uri.authority == SHARED_STORAGE && refusedAsNull { DocumentsContract.isTreeUri(uri) } == true

/**
 * Whether [uri] is a document in a chosen folder: a document of a tree of the storage's provider.
 */
internal fun isFolderAddress(uri: Uri): Boolean =
    isTree(uri) && refusedAsNull { DocumentsContract.getDocumentId(uri) } != null

/**
 * Whether [text] is what Android's [template] makes, with any words for its one value (`%1$s`) or
 * none.
 */
internal fun describes(template: String, text: String): Boolean {
    val at = template.indexOf("%1\$s")
    if (at < 0) return text == template
    val before = template.substring(0, at)
    val after = template.substring(at + 4)
    return text.length > before.length + after.length &&
        text.startsWith(before) &&
        text.endsWith(after)
}
