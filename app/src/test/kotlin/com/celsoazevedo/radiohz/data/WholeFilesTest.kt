package com.celsoazevedo.radiohz.data

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * docs/data.md, damage to each store: a file written whole replaces the one there, and a write that
 * fails leaves no temporary file behind.
 */
class WholeFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun aFileWrittenWholeReplacesTheOneThereAndLeavesNothingElse() {
        val file = folder.newFile("note").apply { writeText("old") }

        writeWhole(file, "new".toByteArray())

        assertArrayEquals("new".toByteArray(), file.readBytes())
        assertEquals(listOf("note"), folder.root.list()!!.toList())
    }

    @Test
    fun aWriteThatCannotBeMovedIntoPlaceThrowsAndLeavesNoTemporaryFile() {
        // A folder with a file in it cannot be replaced by a rename.
        val file = folder.newFolder("note").apply { resolve("inside").writeText("x") }

        assertThrows(IOException::class.java) { writeWhole(file, "new".toByteArray()) }

        assertEquals(listOf("note"), folder.root.list()!!.toList())
    }
}
