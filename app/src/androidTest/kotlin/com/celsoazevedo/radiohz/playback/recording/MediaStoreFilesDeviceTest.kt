package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.validation.recordingFileName
import java.io.FileOutputStream
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, where files go, file name, recovery and missing files, free space and sharing:
 * the media store life of a recording's file as Android 10 and Android 16 really behave, which
 * Robolectric cannot show. Every entry made is deleted afterwards.
 */
@RunWith(AndroidJUnit4::class)
class MediaStoreFilesDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = MediaStoreFiles(context)
    private val made = mutableListOf<String>()
    private val tone = asset("lc.aac")

    @After
    fun deleteEverything() {
        made.forEach(files::delete)
    }

    /** Where files go: pending in Music/RadioHz, written, then published; no permission needed. */
    @Test
    fun aFileIsMadePendingWrittenAndPublished() {
        assertEquals(
            "No storage permission",
            PackageManager.PERMISSION_DENIED,
            context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE),
        )
        val created = create("radiohz-test-life.aac", "audio/aac")
        assertEquals("1", column(created.uri, MediaStore.Audio.Media.IS_PENDING))
        assertEquals("Music/RadioHz/", column(created.uri, MediaStore.Audio.Media.RELATIVE_PATH))
        @Suppress("DEPRECATION")
        val path = checkNotNull(column(created.uri, MediaStore.Audio.Media.DATA))
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            assertTrue(
                "Final name on disk while pending: $path",
                path.endsWith("/radiohz-test-life.aac"),
            )
        } else {
            assertTrue("Hidden while pending: $path", "/.pending-" in path)
        }

        write(created.uri, tone)
        val name = files.publish(created.uri)?.name

        assertEquals("radiohz-test-life.aac", name)
        assertEquals("0", column(created.uri, MediaStore.Audio.Media.IS_PENDING))
        assertEquals("1", column(created.uri, MediaStore.Audio.Media.IS_MUSIC))
        assertArrayEquals(tone, read(created.uri))
        assertTrue(files.exists(created.uri))
    }

    /**
     * Formats: the MIME type matches the extension, so Android adds none; Android 16 stores
     * audio/aac-adts once the AAC file is published. Opus and Vorbis are audio/ogg, FLAC
     * audio/flac.
     */
    @Test
    fun theMimeTypeMatchesTheExtension() {
        val aac = create("radiohz-test-mime.aac", "audio/aac")
        val mp3 = create("radiohz-test-mime.mp3", "audio/mpeg")
        write(aac.uri, tone)
        write(mp3.uri, asset("mp3-44k.mp3"))

        assertEquals("radiohz-test-mime.aac", files.publish(aac.uri)?.name)
        assertEquals("radiohz-test-mime.mp3", files.publish(mp3.uri)?.name)

        val aacType = column(aac.uri, MediaStore.Audio.Media.MIME_TYPE)
        assertTrue(aacType, aacType == "audio/aac" || aacType == "audio/aac-adts")
        assertEquals("audio/mpeg", column(mp3.uri, MediaStore.Audio.Media.MIME_TYPE))

        for ((name, mimeType, fixture) in
            listOf(
                Triple("radiohz-test-mime.opus", "audio/ogg", "opus.ogg"),
                Triple("radiohz-test-mime.ogg", "audio/ogg", "vorbis.ogg"),
                Triple("radiohz-test-mime.flac", "audio/flac", "flac.flac"),
            )) {
            val file = create(name, mimeType)
            write(file.uri, asset(fixture))
            assertEquals(name, files.publish(file.uri)?.name)
            val stored = column(file.uri, MediaStore.Audio.Media.MIME_TYPE)
            Log.i("MediaStoreFilesDeviceTest", "$name, given $mimeType, stored $stored")
            assertEquals(name, mimeType, stored)
        }
    }

    /**
     * File name: Android settles a clash by adding a number, when the entry is made (Android 10) or
     * when it is published (Android 11 and later), so the name is read back after publishing.
     */
    @Test
    fun aClashGetsANumberAndThePublishedNameSaysSo() {
        val first = create("radiohz-test-clash.aac", "audio/aac")
        write(first.uri, tone)
        assertEquals("radiohz-test-clash.aac", files.publish(first.uri)?.name)

        val second = create("radiohz-test-clash.aac", "audio/aac")
        write(second.uri, tone)
        val name = files.publish(second.uri)?.name

        assertEquals("radiohz-test-clash (1).aac", name)
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            assertEquals("Android 10 settles it at once", name, second.name)
        } else {
            assertEquals(
                "Android 11 and later at publishing",
                "radiohz-test-clash.aac",
                second.name,
            )
        }
    }

    /**
     * File name: the app's longest name, 235 bytes of UTF-8, is kept whole; a longer one is cut by
     * Android 11 and later, and the name read back is the one Android gave.
     */
    @Test
    fun aVeryLongNameIsKeptAndALongerOneIsReadBackAsAndroidCutIt() {
        val longest =
            recordingFileName(LocalDateTime.of(2026, 12, 6, 21, 14), "Radio ".repeat(80), "aac")
        assertEquals(235, longest.toByteArray().size)
        val kept = create(longest, "audio/aac")
        write(kept.uri, tone)
        assertEquals(longest, files.publish(kept.uri)?.name)

        val tooLong = "radiohz-test-" + "x".repeat(255 - 13 - 4) + ".aac"
        val cut = create(tooLong, "audio/aac")
        write(cut.uri, tone)
        val name = checkNotNull(files.publish(cut.uri)?.name)
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            assertEquals(tooLong, name)
        } else {
            assertNotEquals(tooLong, name)
            assertTrue(name, name.endsWith(".aac") && name.toByteArray().size < 255)
        }
        assertEquals(name, column(cut.uri, MediaStore.Audio.Media.DISPLAY_NAME))
    }

    /**
     * Recovery and missing files: a file deleted from outside while being written still takes
     * writes without complaint; publishing finds it gone, on Android 10 by opening it once.
     */
    @Test
    fun aFileDeletedFromOutsideWhileWrittenIsGoneAtPublishing() {
        val created = create("radiohz-test-deleted.aac", "audio/aac")
        @Suppress("DEPRECATION")
        val path = checkNotNull(column(created.uri, MediaStore.Audio.Media.DATA))
        val descriptor = checkNotNull(files.open(created.uri))
        val output = FileOutputStream(descriptor.fileDescriptor)
        output.write(tone, 0, 10_000)

        shell("rm $path")
        output.write(tone, 10_000, 10_000)
        descriptor.fileDescriptor.sync()
        descriptor.close()

        assertNull(files.publish(created.uri))
        assertFalse(files.exists(created.uri))
    }

    /** Recovery: the app opens its own pending entry by its address, to read and write. */
    @Test
    fun aPendingFileOpensByItsAddress() {
        val created = create("radiohz-test-pending.aac", "audio/aac")
        write(created.uri, tone)

        checkNotNull(files.open(created.uri)).use { descriptor ->
            FileOutputStream(descriptor.fileDescriptor).channel.truncate(100)
        }

        assertEquals(100, read(created.uri).size)
        assertEquals("1", column(created.uri, MediaStore.Audio.Media.IS_PENDING))
    }

    /** The player interface: deleting a recording deletes its file and its entry. */
    @Test
    fun deletingRemovesTheFileAndTheEntry() {
        val created = create("radiohz-test-delete.aac", "audio/aac")
        write(created.uri, tone)
        files.publish(created.uri)

        files.delete(created.uri)

        assertFalse(files.exists(created.uri))
        assertNull(column(created.uri, MediaStore.Audio.Media.DISPLAY_NAME))
        assertNull(files.open(created.uri))
    }

    /**
     * Free space: StatFs on the external storage directory on Android 10, on the primary storage
     * volume's directory from Android 11; the figure the file system gives.
     */
    @Test
    fun freeSpaceIsMeasuredOnTheSharedStorage() {
        val free = files.freeSpaceBytes()

        @Suppress("DEPRECATION") val external = Environment.getExternalStorageDirectory()
        val directory =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.getSystemService(StorageManager::class.java).primaryStorageVolume.directory
            } else {
                external
            }
        val expected = StatFs(checkNotNull(directory).path).availableBytes
        assertTrue("$free and $expected", free > 0)
        assertTrue("$free and $expected", kotlin.math.abs(free - expected) < 50L * 1024 * 1024)
        assertTrue(kotlin.math.abs(free - external.usableSpace) < 50L * 1024 * 1024)
    }

    /**
     * Sharing: the app can grant another app read access to one recording alone, as Share and Open
     * with another app do with FLAG_GRANT_READ_URI_PERMISSION; there is no FileProvider. The other
     * app is the test APK, a separate package with its own user ID.
     */
    @Test
    fun anotherAppCanBeGrantedOneFileAlone() {
        val shared = create("radiohz-test-shared.aac", "audio/aac")
        val other = create("radiohz-test-other.aac", "audio/aac")
        listOf(shared, other).forEach {
            write(it.uri, tone)
            files.publish(it.uri)
        }
        val testPackage = InstrumentationRegistry.getInstrumentation().context.packageName
        val testUid = context.packageManager.getPackageUid(testPackage, 0)
        assertNotEquals(Process.myUid(), testUid)
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        assertEquals(DENIED, context.checkUriPermission(shared.uri.toUri(), 0, testUid, read))

        context.grantUriPermission(testPackage, shared.uri.toUri(), read)
        try {
            assertEquals(GRANTED, context.checkUriPermission(shared.uri.toUri(), 0, testUid, read))
            assertEquals(DENIED, context.checkUriPermission(other.uri.toUri(), 0, testUid, read))
        } finally {
            context.revokeUriPermission(shared.uri.toUri(), read)
        }
    }

    private fun create(name: String, mimeType: String): StoredFile =
        checkNotNull(files.create(name, mimeType)).also { made += it.uri }

    private fun write(uri: String, bytes: ByteArray) =
        checkNotNull(files.open(uri)).use { FileOutputStream(it.fileDescriptor).write(bytes) }

    private fun read(uri: String): ByteArray =
        checkNotNull(context.contentResolver.openInputStream(uri.toUri())).use { it.readBytes() }

    private fun column(uri: String, column: String) = mediaStoreColumn(context, uri.toUri(), column)

    private companion object {
        const val GRANTED = PackageManager.PERMISSION_GRANTED
        const val DENIED = PackageManager.PERMISSION_DENIED
    }
}
