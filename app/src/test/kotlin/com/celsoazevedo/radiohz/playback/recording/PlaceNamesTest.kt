package com.celsoazevedo.radiohz.playback.recording

import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, where files go: a recording in progress in a chosen folder has a hidden name, a
 * dot before its name and `.part` after it; a removable volume is a USB drive when Android
 * describes it with its words for one, a maker's name perhaps before them; a recording's address in
 * a chosen folder is a document of a tree of the storage's own documents provider.
 */
@RunWith(AndroidJUnit4::class)
class PlaceNamesTest {
    @Test
    fun aHiddenNameIsADotThenTheNameThenPart() {
        assertEquals(".20261206-2114_KEXP.aac.part", hiddenName("20261206-2114_KEXP.aac"))
        assertEquals("20261206-2114_KEXP.aac", shownName(".20261206-2114_KEXP.aac.part"))
        assertNull("Published already", shownName("20261206-2114_KEXP.aac"))
        assertNull(shownName(".part"))
        assertNull(shownName("..part"))
    }

    @Test
    fun aDescriptionMadeFromAndroidsWordsForAUsbDriveIsOne() {
        assertTrue(describes("USB drive", "USB drive"))
        assertTrue(describes("%1\$s USB drive", "SanDisk USB drive"))
        assertFalse(describes("%1\$s USB drive", " USB drive"))
        assertFalse(describes("USB drive", "SD card"))
        assertFalse(describes("%1\$s USB drive", "SanDisk SD card"))
        assertTrue(describes("Clé USB %1\$s", "Clé USB SanDisk"))
    }

    @Test
    fun onlyDocumentsOfTheStoragesTreesAreAChosenFoldersAddresses() {
        val storage = "content://com.android.externalstorage.documents"
        assertTrue(
            isFolderAddress("$storage/tree/primary%3AMine/document/primary%3AMine%2Fa.aac".toUri()),
        )
        assertFalse("The tree itself", isFolderAddress("$storage/tree/primary%3AMine".toUri()))
        assertFalse(isFolderAddress("$storage/document/primary%3AMine%2Fa.aac".toUri()))
        assertFalse(isFolderAddress("content://media/external_primary/audio/media/1".toUri()))
        assertFalse(
            isFolderAddress(
                "content://com.example.cloud/tree/a/document/b".toUri(),
            ),
        )
    }
}
