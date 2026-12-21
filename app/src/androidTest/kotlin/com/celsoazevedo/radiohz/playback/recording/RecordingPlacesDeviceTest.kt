package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.RoomRecordingIndex
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.ui.MainActivity
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, where files go, free space and recovery: the places recordings go to as Android
 * 10, 14 and 16 really give them, which Robolectric cannot show. The storage volumes and what the
 * app takes each for are written to the log. An SD card is tested where the emulator has one (a
 * virtual SD card, or vold's virtual disk: `sm set-virtual-disk true`, then `sm partition <disk>
 * public`); a chosen folder through the system's folder picker, driven as a user would. Every file
 * made is deleted afterwards.
 */
@RunWith(AndroidJUnit4::class)
class RecordingPlacesDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val places = PhoneRecordingPlaces(context)
    private val tone = asset("lc.aac")
    private val made = mutableListOf<Pair<RecordingFiles, String>>()

    @After
    fun deleteEverything() {
        made.forEach { (files, uri) -> files.delete(uri) }
        places.releaseFolders(emptyList())
    }

    /**
     * Volumes: the phone's own is always there, by the media store's name; every removable volume
     * mounted that the media store lists is offered as an SD card or a USB drive.
     */
    @Test
    fun theVolumesAreThePhonesAndThoseTheMediaStoreLists() {
        val names = MediaStore.getExternalVolumeNames(context)
        val storage = context.getSystemService(StorageManager::class.java)
        storage.storageVolumes.forEach {
            Log.i(
                TAG,
                "Volume ${it.uuid}, ${it.getDescription(context)}, ${it.state}, removable ${it.isRemovable}",
            )
        }
        Log.i(TAG, "Media store volumes $names")
        val offered = places.storage(Settings())
        Log.i(
            TAG,
            "Offered: SD card ${offered.sdCard}, USB drive ${offered.usbDrive}, ${offered.volumes}",
        )

        assertTrue(PHONE_VOLUME in places.volumes())
        val removable =
            storage.storageVolumes.filter {
                it.isRemovable &&
                    it.state == Environment.MEDIA_MOUNTED &&
                    it.uuid?.lowercase(Locale.ROOT) in names
            }
        assertEquals(removable.isNotEmpty(), offered.sdCard || offered.usbDrive)
        removable.forEach {
            assertTrue(checkNotNull(it.uuid).lowercase(Locale.ROOT) in places.volumes())
        }
    }

    /**
     * An SD card: the recording goes to Music/RadioHz on it, through the media store on its volume;
     * its free space is the card's; a deleted Music/RadioHz is made again by the next recording.
     */
    @Test
    fun anSdCardGetsTheRecordingInMusicRadioHzOnIt() {
        val target = places.target(Settings(recordingPlace = RecordingPlace.SdCard))
        assumeTrue("No SD card", target.missing == null)
        assertEquals(RecordingPlace.SdCard, target.place)
        assertNotEquals(PHONE_VOLUME, target.volume)
        val card = sdCardDirectory(target.volume)

        val first = writeAndPublish(target.files, "radiohz-test-card.aac")
        assertEquals("radiohz-test-card.aac", first.name)
        assertTrue(first.uri, first.uri.startsWith("content://media/${target.volume}/"))
        assertEquals(
            "Music/RadioHz/",
            mediaStoreColumn(context, first.uri.toUri(), MediaStore.Audio.Media.RELATIVE_PATH),
        )
        assertTrue(onDisk(File(card, "Music/RadioHz/radiohz-test-card.aac")))
        val free = target.files.freeSpaceBytes()
        val expected = StatFs(card.path).availableBytes
        Log.i(TAG, "SD card at $card, $free bytes free, StatFs $expected")
        assertTrue("$free", free > 0)
        assertTrue("$free and $expected", kotlin.math.abs(free - expected) < 10L * 1024 * 1024)

        target.files.delete(first.uri)
        made.clear()
        shell("rm -r ${card.path}/Music/RadioHz")
        val again = writeAndPublish(target.files, "radiohz-test-again.aac")
        assertTrue("Made again", onDisk(File(card, "Music/RadioHz/radiohz-test-again.aac")))
        assertArrayEquals(tone, read(again.uri))
    }

    /** On the phone, a deleted Music/RadioHz is made again by the next recording too. */
    @Test
    fun aDeletedMusicRadioHzOnThePhoneIsMadeAgain() {
        val target = places.target(Settings())
        @Suppress("DEPRECATION") val phone = Environment.getExternalStorageDirectory()
        writeAndPublish(target.files, "radiohz-test-phone.aac").let { target.files.delete(it.uri) }
        made.clear()
        if (shell("ls ${phone.path}/Music/RadioHz").isEmpty())
            shell("rm -r ${phone.path}/Music/RadioHz")

        val again = writeAndPublish(target.files, "radiohz-test-phone-again.aac")

        assertEquals("radiohz-test-phone-again.aac", again.name)
        assertEquals(
            "Music/RadioHz/",
            mediaStoreColumn(context, again.uri.toUri(), MediaStore.Audio.Media.RELATIVE_PATH),
        )
    }

    /**
     * A chosen folder: taken through the system's folder picker, written through the storage's
     * provider under a hidden name, renamed when published, its name read back; recovered through
     * the app's index; its free space that of its volume; and when it is deleted, a recording goes
     * to the phone.
     */
    @Test
    fun aFolderChosenInThePickerIsWrittenThroughItsProvider() {
        @Suppress("DEPRECATION") val phone = Environment.getExternalStorageDirectory()
        val folder = File(phone, "Music/RadioHzPicked")
        shell("mkdir -p ${folder.path}")
        val tree = pickFolder("primary:Music/RadioHzPicked")
        Log.i(TAG, "Picked $tree")
        assertTrue(places.takeFolder(tree))
        val settings = Settings(recordingPlace = RecordingPlace.Folder, recordingFolder = tree)
        val target = places.target(settings)
        assertNull(target.missing)
        assertEquals(PHONE_VOLUME, target.volume)

        val created = checkNotNull(target.files.create("radiohz-test-folder.aac", "audio/aac"))
        made += target.files to created.uri
        assertEquals(".radiohz-test-folder.aac.part", displayName(created.uri))
        checkNotNull(target.files.open(created.uri)).use {
            FileOutputStream(it.fileDescriptor).write(tone)
        }
        val published = checkNotNull(target.files.publish(created.uri))
        made += target.files to published.uri
        assertEquals("radiohz-test-folder.aac", published.name)
        assertNotEquals(created.uri, published.uri)
        assertArrayEquals(tone, read(published.uri))
        assertTrue(onDisk(File(folder, "radiohz-test-folder.aac")))
        assertFalse(onDisk(File(folder, ".radiohz-test-folder.aac.part")))

        // A clash gets a number from the provider.
        val second = writeAndPublish(target.files, "radiohz-test-folder.aac")
        assertEquals("radiohz-test-folder (1).aac", second.name)

        val free = target.files.freeSpaceBytes()
        assertTrue("$free", free > 0)
        assertEquals(places.storage(settings).folderName, "RadioHzPicked")

        shell("rm -r ${folder.path}")
        val gone = places.target(settings)
        assertEquals(RecordingPlace.Folder, gone.missing)
        assertEquals(RecordingPlace.Phone, gone.place)
        made.clear()
    }

    /**
     * Recovery: a chosen folder's file left in progress is trimmed and renamed at the next start.
     */
    @Test
    fun aFolderFileLeftInProgressIsRecoveredThroughTheIndex() {
        @Suppress("DEPRECATION") val phone = Environment.getExternalStorageDirectory()
        val folder = File(phone, "Music/RadioHzPicked")
        shell("mkdir -p ${folder.path}")
        val tree = pickFolder("primary:Music/RadioHzPicked")
        assertTrue(places.takeFolder(tree))
        val target =
            places.target(Settings(recordingPlace = RecordingPlace.Folder, recordingFolder = tree))
        val created = checkNotNull(target.files.create("radiohz-test-left.aac", "audio/aac"))
        checkNotNull(target.files.open(created.uri)).use {
            FileOutputStream(it.fileDescriptor).write(tone, 0, tone.size - 5)
        }
        val database = Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
        val index = RoomRecordingIndex(database)
        val station = deviceStation()
        try {
            val id = runBlocking {
                database.stationDao().upsert(listOf(station.toEntity()))
                index.add(
                    station.id,
                    Instant.now(),
                    RecordingFormat.Aac,
                    RecordingPlace.Folder,
                    target.volume,
                    created.uri,
                    created.name,
                )
            }

            // The recorder's scope outlives the recovery: it also gives up folders no longer
            // needed.
            val work = recorderScope()
            try {
                runBlocking {
                    MediaStoreRecorder(context, places, index, {}, work).recover().join()
                }
            } finally {
                work.stopAndJoin()
            }

            val recovered = runBlocking { index.recordings.first() }.single { it.id == id }
            made += target.files to recovered.uri
            assertFalse(recovered.inProgress)
            assertEquals("radiohz-test-left.aac", displayName(recovered.uri))
            assertTrue(recovered.sizeBytes in 1 until tone.size.toLong())
            assertEquals(recovered.sizeBytes, read(recovered.uri).size.toLong())
        } finally {
            database.close()
            shell("rm -r ${folder.path}")
        }
    }

    /** A folder of any provider but the storage's, as a cloud one, is refused. */
    @Test
    fun aFolderOfAnotherProviderIsRefused() {
        assertFalse(
            places.takeFolder("content://com.android.providers.downloads.documents/tree/downloads"),
        )
        assertFalse(places.takeFolder("content://media/external_primary/audio/media/1"))
    }

    private fun writeAndPublish(files: RecordingFiles, name: String): StoredFile {
        val created = checkNotNull(files.create(name, "audio/aac"))
        made += files to created.uri
        checkNotNull(files.open(created.uri)).use {
            FileOutputStream(it.fileDescriptor).write(tone)
        }
        return checkNotNull(files.publish(created.uri)).also { made += files to it.uri }
    }

    /**
     * Opens the system's folder picker at the document [documentId] from the app's own screen, as
     * Settings does, and chooses that folder as a user would: Use this folder (Allow access on
     * Android 10), then Allow. Returns the tree the picker gave.
     */
    private fun pickFolder(documentId: String): String {
        val picked = AtomicReference<Uri?>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.activityResultRegistry
                    .register("folder", ActivityResultContracts.OpenDocumentTree()) {
                        picked.set(it)
                    }
                    .launch(DocumentsContract.buildDocumentUri(SHARED_STORAGE, documentId))
            }
            click(
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) "Allow access to"
                else "Use this folder",
            )
            click("Allow", whole = true)
            waitFor { picked.get() != null }
        }
        return checkNotNull(picked.get()).toString()
    }

    /**
     * Clicks the control whose text starts with [text], or is [text] when [whole], in any case,
     * once it shows.
     */
    private fun click(text: String, whole: Boolean = false) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        var node: AccessibilityNodeInfo? = null
        waitFor {
            node =
                automation.windows
                    .mapNotNull { it.root }
                    .plus(listOfNotNull(automation.rootInActiveWindow))
                    .firstNotNullOfOrNull { find(it, text, whole) }
            node != null
        }
        var clickable = node
        while (clickable != null && !clickable.isClickable) clickable = clickable.parent
        assertTrue(
            "$text clicked",
            checkNotNull(clickable).performAction(AccessibilityNodeInfo.ACTION_CLICK),
        )
    }

    private fun find(
        node: AccessibilityNodeInfo,
        text: String,
        whole: Boolean,
    ): AccessibilityNodeInfo? {
        val shown = node.text?.toString()
        val matches =
            if (whole) shown.equals(text, ignoreCase = true)
            else shown?.startsWith(text, ignoreCase = true) == true
        if (matches) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let { find(it, text, whole) }
            if (found != null) return found
        }
        return null
    }

    /** Whether [file] is on the disk, as the shell sees it: Android 10 hides it from the app. */
    private fun onDisk(file: File): Boolean = shell("ls ${file.path}") == file.path

    private fun sdCardDirectory(volume: String): File {
        val storage = context.getSystemService(StorageManager::class.java)
        val card = storage.storageVolumes.first { it.uuid?.lowercase(Locale.ROOT) == volume }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) checkNotNull(card.directory)
        else File("/storage", checkNotNull(card.uuid))
    }

    private fun displayName(uri: String): String? =
        context.contentResolver
            .query(
                uri.toUri(),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun read(uri: String): ByteArray =
        checkNotNull(context.contentResolver.openInputStream(uri.toUri())).use { it.readBytes() }

    private companion object {
        const val TAG = "RecordingPlacesDeviceTest"
    }
}
