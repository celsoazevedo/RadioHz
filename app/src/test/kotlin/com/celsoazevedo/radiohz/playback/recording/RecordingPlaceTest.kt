package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.recording.FakeRecordingPlaces.Companion.FOLDER_TREE
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.SampleData
import kotlin.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, where files go, recovery and missing files: a recording goes to the place the
 * settings choose, or to the phone with a message when that place is not there at Record; storage
 * taken out during a recording stops it and leaves it in progress, for recovery once the storage is
 * back; recordings on storage that is not there are kept, and deleting one removes its row only.
 */
@RunWith(AndroidJUnit4::class)
class RecordingPlaceTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val settings = MutableStateFlow(Settings())
    private val real = RealRecorder(settings = settings)
    private val rig = PlayerRig(real::make)
    private val places = real.places
    private val lc = fixture("lc.aac")

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    @Test
    fun anSdCardChosenAndThereGetsTheRecordingOnItsVolume() {
        val card = places.add(RecordingPlace.SdCard, SD_CARD)
        choose(RecordingPlace.SdCard)

        val row = recordAndStop()

        assertEquals(RecordingPlace.SdCard, row.place)
        assertEquals(SD_CARD, row.volume)
        assertTrue(card.holds(row.uri))
        assertFalse(card.isPending(row.uri))
        assertTrue(real.files.created.isEmpty())
        assertTrue(rig.player.messages.value.isEmpty())
    }

    @Test
    fun aUsbDriveChosenAndThereGetsTheRecordingOnItsVolume() {
        val drive = places.add(RecordingPlace.UsbDrive, USB_DRIVE)
        choose(RecordingPlace.UsbDrive)

        val row = recordAndStop()

        assertEquals(RecordingPlace.UsbDrive, row.place)
        assertEquals(USB_DRIVE, row.volume)
        assertTrue(drive.holds(row.uri))
    }

    /**
     * A chosen folder's file is renamed as it is published, which gives it a new address: the row
     * stores the address and the name it has then.
     */
    @Test
    fun aChosenFoldersFileIsPublishedUnderANewAddressWhichTheRowKeeps() {
        val folder = places.add(RecordingPlace.Folder, SD_CARD)
        choose(RecordingPlace.Folder, FOLDER_TREE)
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac"))
        val inProgress = rig.startRecording()
        assertTrue(folder.isPending(inProgress.uri))
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        val row = checkNotNull(rig.stopRecording(inProgress.id))

        assertTrue(folder.holds(row.uri))
        assertFalse("Renamed: a new address", row.uri == inProgress.uri)
        assertFalse(folder.isPending(row.uri))
        assertEquals(RecordingPlace.Folder, row.place)
        assertEquals(SD_CARD, row.volume)
        assertEquals(folder.name(row.uri), rig.recordings.fileName(row.id))
    }

    /** At Record, a place chosen that is not there gives the phone, and its message. */
    @Test
    fun aPlaceChosenThatIsNotThereGivesThePhoneWithItsMessage() {
        val expected =
            mapOf(
                RecordingPlace.SdCard to PlayerMessage.SdCardNotAvailable,
                RecordingPlace.UsbDrive to PlayerMessage.UsbDriveNotAvailable,
                RecordingPlace.Folder to PlayerMessage.FolderNotAvailable,
            )
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac"))
        for ((place, message) in expected) {
            places.add(place, "$place".lowercase())
            places.takeOut(place)
            choose(place, FOLDER_TREE)

            val row = rig.startRecording()
            rig.runUntilMessage(message)
            rig.stopRecording(row.id)

            assertEquals("$place", RecordingPlace.Phone, row.place)
            assertEquals("$place", PHONE_VOLUME, row.volume)
            assertTrue("$place", real.files.holds(row.uri))
            assertEquals("$place", setOf(message), rig.player.messages.value)
            rig.player.messageShown(message)
            rig.runUntil { rig.player.messages.value.isEmpty() }
        }
    }

    /**
     * Storage taken out during a recording: writes fail, the recording stops with a message, and
     * its row stays in progress, listed, for recovery once the storage is back, which History's
     * check does when it is opened.
     */
    @Test
    fun storageTakenOutStopsTheRecordingWhichIsRecoveredOnceItIsBack() {
        val card = places.add(RecordingPlace.SdCard, SD_CARD)
        choose(RecordingPlace.SdCard)
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac"))
        val inProgress = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        places.takeOut(RecordingPlace.SdCard)
        // The file is synced next, which fails on storage that is out, as any write to it does.
        real.elapsedMs.addAndGet(SYNC_EVERY_MS)
        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)
        rig.runUntilRecording(RecordingState.Available)
        runBlocking { rig.player.removeMissingRecordings() }

        val left = rig.recordings.current.single()
        assertEquals(inProgress.id, left.id)
        assertTrue("Left in progress", left.inProgress)

        places.putBack(RecordingPlace.SdCard)
        runBlocking { rig.player.removeMissingRecordings() }

        val recovered = rig.recordings.current.single()
        assertFalse(recovered.inProgress)
        assertFalse(card.isPending(recovered.uri))
        assertTrue(recovered.sizeBytes > 0)
        assertEquals(recovered.sizeBytes, card.bytes(recovered.uri).size.toLong())
    }

    /** Recovery at start waits for storage that is not there, and recovers it when it is. */
    @Test
    fun recoveryLeavesARecordingOnStorageThatIsNotThere() {
        val card = places.add(RecordingPlace.SdCard, SD_CARD)
        val uri = card.putPending("a.aac", lc.copyOf(lc.size - 5), "audio/aac")
        val id = add(RecordingPlace.SdCard, SD_CARD, uri, inProgress = true)
        places.takeOut(RecordingPlace.SdCard)

        runBlocking { rig.recorder.recover().join() }

        assertTrue(rig.recordings.current.single { it.id == id }.inProgress)
        places.putBack(RecordingPlace.SdCard)
        assertTrue(card.isPending(uri))
    }

    /** Recovery through the app's index finds a chosen folder's file by its stored address. */
    @Test
    fun recoveryRenamesAChosenFoldersFileLeftInProgress() {
        val folder = places.add(RecordingPlace.Folder, PHONE_VOLUME)
        val uri = folder.putPending("b.aac", lc.copyOf(lc.size - 5), "audio/aac")
        val id = add(RecordingPlace.Folder, PHONE_VOLUME, uri, inProgress = true)

        runBlocking { rig.recorder.recover().join() }

        val recovered = rig.recordings.current.single { it.id == id }
        assertFalse(recovered.inProgress)
        assertFalse("Renamed: a new address", recovered.uri == uri)
        assertFalse(folder.isPending(recovered.uri))
        assertEquals("b.aac", rig.recordings.fileName(id))
    }

    /**
     * Rows on storage that is not there are kept by History's check, and deleting one removes the
     * row only: the file stays where it is.
     */
    @Test
    fun aRecordingOnStorageThatIsNotThereIsKeptAndDeletingItRemovesTheRowOnly() {
        val card = places.add(RecordingPlace.SdCard, SD_CARD)
        val uri = card.putPending("c.aac", lc, "audio/aac").also { card.publish(it) }
        val id = add(RecordingPlace.SdCard, SD_CARD, uri, inProgress = false)
        places.takeOut(RecordingPlace.SdCard)

        runBlocking { rig.player.removeMissingRecordings() }
        assertEquals(listOf(id), rig.recordings.current.map { it.id })

        runBlocking { rig.player.deleteRecording(id) }

        assertTrue(rig.recordings.current.isEmpty())
        places.putBack(RecordingPlace.SdCard)
        assertTrue("The file stays", card.exists(uri))
    }

    /**
     * A chosen folder is taken only from the storage's own documents provider; the folders that
     * hold recordings, and the one chosen, keep their permission.
     */
    @Test
    fun onlyAFolderOfTheStoragesProviderIsTakenAndFoldersWithRecordingsAreKept() {
        val folder = places.add(RecordingPlace.Folder, PHONE_VOLUME)
        val uri = folder.putPending("d.aac", lc, "audio/aac")
        add(RecordingPlace.Folder, PHONE_VOLUME, uri, inProgress = false)
        val cloud = "content://com.google.android.apps.docs.storage/tree/acc%3D1%3Bdoc%3Dfolder"

        assertFalse(runBlocking { rig.player.chooseRecordingFolder(cloud) })
        assertTrue(places.released.isEmpty())

        assertTrue(runBlocking { rig.player.chooseRecordingFolder(FOLDER_TREE) })
        assertEquals(listOf(listOf(uri, FOLDER_TREE)), places.released)
    }

    /**
     * The permission to a folder the settings no longer save to is given up as the place moves away
     * from it, keeping the folders recordings are in; after the start-up recovery, the folder
     * chosen is kept.
     */
    @Test
    fun movingAwayFromAFolderGivesUpItsPermissionUnlessARecordingIsInIt() {
        val phone = real.files.putPending("p.aac", lc, "audio/aac")
        add(RecordingPlace.Phone, PHONE_VOLUME, phone, inProgress = false)
        choose(RecordingPlace.Folder, FOLDER_TREE)

        runBlocking { rig.recorder.recover().join() }
        rig.runUntil { places.released.isNotEmpty() }
        assertEquals(listOf(phone, FOLDER_TREE), places.released.last())

        choose(RecordingPlace.Phone, FOLDER_TREE)
        rig.runUntil { places.released.size == 2 }
        assertEquals(listOf(phone), places.released.last())
    }

    /** Once the last recording in a folder is deleted, its permission is given up. */
    @Test
    fun deletingTheLastRecordingInAFolderGivesUpItsPermission() {
        val folder = places.add(RecordingPlace.Folder, PHONE_VOLUME)
        val inFolder = folder.putPending("d.aac", lc, "audio/aac")
        val id = add(RecordingPlace.Folder, PHONE_VOLUME, inFolder, inProgress = false)

        runBlocking { rig.recorder.recover().join() }
        rig.runUntil { places.released.isNotEmpty() }
        assertEquals(listOf(inFolder), places.released.last())

        runBlocking { rig.player.deleteRecording(id) }
        rig.runUntil { places.released.size == 2 }
        assertEquals(emptyList<String>(), places.released.last())
    }

    /** The storage the screens show follows the place the settings choose. */
    @Test
    fun theStorageShownIsThePlaceChosen() {
        places.add(RecordingPlace.SdCard, SD_CARD).freeSpace = 7_000_000_000
        choose(RecordingPlace.SdCard)

        val there = runBlocking { rig.player.recordingStorage() }
        places.takeOut(RecordingPlace.SdCard)
        val missing = runBlocking { rig.player.recordingStorage() }

        assertEquals(RecordingPlace.SdCard, there.place)
        assertTrue(there.available)
        assertEquals(7_000_000_000, there.freeBytes)
        assertEquals(setOf(PHONE_VOLUME, SD_CARD), there.volumes)
        assertFalse(missing.available)
        assertNull(missing.freeBytes)
        assertEquals(setOf(PHONE_VOLUME), missing.volumes)
    }

    private fun choose(place: RecordingPlace, folder: String? = null) {
        settings.value = Settings(recordingPlace = place, recordingFolder = folder)
    }

    private fun recordAndStop(): Recording {
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac"))
        val inProgress = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }
        return checkNotNull(rig.stopRecording(inProgress.id))
    }

    /** A row for the file at [uri] in [place] on [volume], as the recorder adds and ends it. */
    private fun add(place: RecordingPlace, volume: String, uri: String, inProgress: Boolean): Long {
        val station = SampleData.harbourJazz.also { rig.stations.put(it) }
        return runBlocking {
            rig.recordings
                .add(station.id, SampleData.NOW, RecordingFormat.Aac, place, volume, uri, "x.aac")
                .also {
                    if (!inProgress) {
                        rig.recordings.update(
                            it,
                            Duration.ZERO,
                            lc.size.toLong(),
                            uri,
                            "x.aac",
                            false,
                        )
                    }
                }
        }
    }

    private companion object {
        const val SD_CARD = "1a2b-3c4d"
        const val USB_DRIVE = "5e6f-7a8b"
    }
}
