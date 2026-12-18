package com.celsoazevedo.radiohz.ui.settings

import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Documents in memory, by address, as the file picker would give them. A document written is kept
 * in [files] once its stream is closed, in place of what it held; reading one not in [files] fails,
 * as a document that cannot be opened does. A test puts an empty document the picker made in
 * [files] with [pickerMade], and a file chosen to replace with its bytes. It puts an address in
 * [unopenable] for a document that cannot be opened for writing, or in [breaking] for one whose
 * stream fails on the first write, and reads [deleted]. A document's size is that of its bytes, or
 * null for one not in [files], unless its address is in [unsized], as from a provider that does not
 * say. Its name is the address's last part, unless its address is in [unnamed].
 */
class FakeDocuments : Documents {
    val files = mutableMapOf<String, ByteArray>()

    val unopenable = mutableSetOf<String>()

    val breaking = mutableSetOf<String>()

    val deleted = mutableListOf<String>()

    val unsized = mutableSetOf<String>()

    val unnamed = mutableSetOf<String>()

    /** Makes the empty document at [address], as the picker makes one to save a backup to. */
    fun pickerMade(address: String) {
        files[address] = ByteArray(0)
    }

    override fun openOutput(address: String): OutputStream {
        if (address in unopenable) throw FileNotFoundException(address)
        return object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (address in breaking) throw IOException("The provider went away")
                super.write(b, off, len)
            }

            override fun write(b: Int) {
                if (address in breaking) throw IOException("The provider went away")
                super.write(b)
            }

            override fun close() {
                files[address] = toByteArray()
            }
        }
    }

    override fun openInput(address: String): InputStream =
        files[address]?.inputStream() ?: throw FileNotFoundException(address)

    override fun size(address: String): Long? =
        files[address]?.size?.toLong()?.takeIf { address !in unsized }

    override fun name(address: String): String? =
        address.substringAfterLast('/').takeIf { address !in unnamed }

    override fun delete(address: String) {
        deleted += address
        files.remove(address)
    }
}
