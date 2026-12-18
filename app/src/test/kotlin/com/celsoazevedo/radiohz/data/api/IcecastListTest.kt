package com.celsoazevedo.radiohz.data.api

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.TestTls
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.testing.TEST_USER_AGENT
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.IOException
import java.io.InputStream
import java.text.Collator
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md, the Icecast directory: the list is read as a stream, with its cap, and only the
 * entries with a usable stream address and a name are kept, checked as stations are. The list comes
 * from a local server and a sample of the real one (app/src/test/resources/icecast).
 */
@RunWith(AndroidJUnit4::class)
class IcecastListTest {
    private val server =
        MockWebServer().apply {
            useHttps(TestTls.shared.serverSockets)
            start()
        }

    @Volatile private var online = true

    private val list =
        IcecastList(
            testHttpClientFactory()
                .icecastClient()
                .newBuilder()
                .sslSocketFactory(TestTls.shared.clientSockets, TestTls.shared.trustManager)
                .build(),
            isOnline = { online },
            address = server.url("/yp.xml"),
        )

    @After
    fun close() {
        server.close()
    }

    @Test
    fun keepsEveryEntryWithAnAddressAndANameSortedByName() {
        val entries = readIcecastList(sample())

        assertEquals(13, entries.size)
        assertEquals(entries.indices.toList(), entries.map { it.position })
        val names = Collator.getInstance()
        assertEquals(entries.sortedWith { a, b -> names.compare(a.name, b.name) }, entries)
        assertEquals(
            IcecastEntryEntity(
                position = 0,
                id = idOf("http://streaming.103radio.fr/128"),
                name = "103 Radio",
                url = "http://streaming.103radio.fr/128",
                tags = "edm dj dance electro big room techno progressive trance",
                codec = "MP3",
                bitrate = 128,
            ),
            entries.single { it.name == "103 Radio" }.copy(position = 0),
        )
        assertEquals(
            mapOf(
                "Стан" to "MP3",
                "Fréquence 3+ French Kiss" to "AAC",
                "RadioCaster Stream" to "AAC+",
                "Romantica HD" to "OGG",
                "G-Radio OGG - 80kbps" to "OGG",
                "[after swim]" to "",
                "vampyre radio mp3" to "MP3",
                "RWfilm" to "",
            ),
            entries.filter { it.name in FORMATS_SHOWN }.associate { it.name to it.codec },
        )
    }

    @Test
    fun aMediaTypeNamesItsFormat() {
        assertEquals("OPUS", icecastFormat("audio/ogg; codecs=opus"))
        assertEquals("AAC", icecastFormat("audio/aac; charset=UTF-8"))
        assertEquals("FLAC", icecastFormat("audio/flac"))
        assertEquals("", icecastFormat("Ogg Vorbis"))
        assertEquals("", icecastFormat(null))
    }

    /**
     * An entry without a usable stream address or a name is left out, and so is one whose address,
     * in its canonical form, an entry before it has; text is checked as a station's is.
     */
    @Test
    fun leavesOutEntriesWithoutAnAddressOrANameAndRepeatedAddresses() {
        val entries =
            readIcecastList(
                """
                <directory>
                <entry><server_name>First</server_name>
                <listen_url> http://Stream.Example:80/live </listen_url></entry>
                <entry><server_name>Same stream</server_name>
                <listen_url>http://stream.example/live</listen_url></entry>
                <entry><server_name>No address</server_name><listen_url /></entry>
                <entry><server_name>Not the web</server_name>
                <listen_url>rtsp://stream.example/live</listen_url></entry>
                <entry><server_name> &#8203; </server_name>
                <listen_url>http://stream.example/unnamed</listen_url></entry>
                <entry><server_name>A &lt;b&gt;  &amp; <![CDATA[c]]></server_name>
                <listen_url>https://stream.example/a</listen_url><bitrate>-5</bitrate>
                <server_type>Pop</server_type><genre>  Jazz,  BLUES </genre></entry>
                </directory>
                """
                    .byteInputStream(),
            )

        assertEquals(
            listOf(
                IcecastEntryEntity(
                    0,
                    idOf("https://stream.example/a"),
                    "A <b> & c",
                    "https://stream.example/a",
                    "jazz, blues",
                    "",
                    0,
                ),
                IcecastEntryEntity(
                    1,
                    idOf("http://stream.example/live"),
                    "First",
                    "http://stream.example/live",
                    "",
                    "",
                    0,
                ),
            ),
            entries,
        )
    }

    @Test
    fun keepsAtMostTheCapOfEntries() {
        val entries = readIcecastList(sample(), maxEntries = 2)

        assertEquals(setOf("Стан", "Fréquence 3+ French Kiss"), entries.map { it.name }.toSet())
    }

    /** A document type declaration could declare entities; it is refused before any is used. */
    @Test
    fun aDocumentTypeDeclarationIsRefused() {
        val failure = failureOf {
            readIcecastList(
                ("""<!DOCTYPE directory [<!ENTITY a "aaaaaaaa">]><directory><entry>""" +
                        "<server_name>&a;</server_name>" +
                        "<listen_url>https://stream.example/a</listen_url></entry></directory>")
                    .byteInputStream(),
            )
        }

        assertTrue("$failure", failure is BadResponseException)
    }

    @Test
    fun aDocumentThatDoesNotParseOrIsNotADirectoryFails() {
        val documents =
            listOf("{}", "<directory><entry><server_name>Cut", "", "<html><body/></html>")
        for (document in documents) {
            val failure = failureOf { readIcecastList(document.byteInputStream()) }

            assertTrue("$document: $failure", failure is BadResponseException)
        }
    }

    @Test
    fun theListIsDownloadedFromItsAddressWithTheAppsUserAgent() = runTest {
        server.enqueue(xml(sample().readBytes().decodeToString()))

        val entries = list.entries()

        assertEquals(13, entries.size)
        val request = checkNotNull(server.takeRequest(10, TimeUnit.SECONDS))
        assertEquals("/yp.xml", request.url.encodedPath)
        assertEquals(TEST_USER_AGENT, request.headers["User-Agent"])
    }

    @Test
    fun aStatusOtherThan200OrATypeOtherThanXmlFails() = runTest {
        server.enqueue(xml("<directory/>", code = 503))
        server.enqueue(xml("<directory/>", type = "text/html"))
        server.enqueue(xml("<directory/>", type = "text/xml; charset=utf-8"))

        assertTrue(failureOf { list.entries() } is BadResponseException)
        assertTrue(failureOf { list.entries() } is BadResponseException)
        assertEquals(emptyList<IcecastEntryEntity>(), list.entries())
    }

    @Test
    fun aListLargerThanTheCapFailsWhileItIsRead() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/xml")
                .body(EndlessEntries())
                .build(),
        )

        val failure = failureOf { list.entries() }

        assertTrue("$failure", failure is TooLargeException || failure?.cause is TooLargeException)
    }

    @Test
    fun offlineNothingIsSent() = runTest {
        online = false

        assertTrue(failureOf { list.entries() } is OfflineException)
        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
    }

    private fun sample(): InputStream =
        checkNotNull(javaClass.getResourceAsStream("/icecast/yp.xml")) { "No sample" }

    private fun xml(body: String, code: Int = 200, type: String = "application/xml") =
        MockResponse.Builder().code(code).addHeader("Content-Type", type).body(body).build()

    private inline fun failureOf(block: () -> Unit): Throwable? =
        try {
            block()
            null
        } catch (e: Throwable) {
            e
        }

    /** A list of entries without end, each without an address. */
    private class EndlessEntries : MockResponseBody {
        override val contentLength = -1L

        override fun writeTo(sink: BufferedSink) {
            val entries = "<entry><server_name>x</server_name></entry>".repeat(1000).toByteArray()
            try {
                sink.writeUtf8("<directory>")
                while (true) {
                    sink.write(entries)
                    sink.flush()
                }
            } catch (_: IOException) {
                // The client hung up at the cap.
            }
        }
    }

    private companion object {
        val FORMATS_SHOWN =
            setOf(
                "Стан",
                "Fréquence 3+ French Kiss",
                "RadioCaster Stream",
                "Romantica HD",
                "G-Radio OGG - 80kbps",
                "[after swim]",
                "vampyre radio mp3",
                "RWfilm",
            )

        fun idOf(address: String): String =
            UUID.nameUUIDFromBytes(address.toByteArray(Charsets.UTF_8)).toString()
    }
}
