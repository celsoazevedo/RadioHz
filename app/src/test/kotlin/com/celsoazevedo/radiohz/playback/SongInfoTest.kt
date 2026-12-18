package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.PrivFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.withinProcessorTime
import com.google.common.collect.ImmutableList
import java.lang.management.ManagementFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/playback.md, song information: from ICY or ID3 in HLS, checked and capped as text from the
 * network. The split into artist and title is the data layer's (SongsTest). On Robolectric for
 * Android's own XML parser.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class SongInfoTest {
    @Test
    fun icySongInformationIsTheStreamTitle() {
        assertEquals("Miles Davis - So What", songText(icy("Miles Davis - So What")))
    }

    @Test
    fun id3SongInformationJoinsTheArtistAndTheTitle() {
        val metadata = Metadata(id3("TPE1", "Miles Davis"), id3("TIT2", "So What"))

        assertEquals("Miles Davis - So What", songText(metadata))
    }

    @Test
    fun id3WithATitleAloneIsTheTitle() {
        assertEquals(
            "Miles Davis - So What",
            songText(Metadata(id3("TIT2", "Miles Davis - So What"))),
        )
    }

    /** An empty title is song information with no text: the station sends none for now. */
    @Test
    fun anEmptyTitleIsEmpty() {
        assertEquals("", songText(icy("")))
        assertEquals("", songText(icy("   ")))
    }

    @Test
    fun metadataWithoutSongInformationIsNone() {
        val headers = IcyHeaders(128_000, "Genre", "Station", null, true, 16_000)
        val timestamp = PrivFrame("com.apple.streaming.transportStreamTimestamp", ByteArray(8))

        assertNull(songText(Metadata(headers)))
        assertNull(songText(Metadata(timestamp)))
        assertNull(songText(Metadata(IcyInfo(ByteArray(0), null, "https://stations.example"))))
    }

    /**
     * Markup, an XML document or fragment as some stations send in place of the song, is not song
     * information, from ICY or ID3; text that only holds the markup characters is.
     */
    @Test
    fun markupIsNotSongInformation() {
        val document = "<?xml version=\"1.0\"?><RadioInfo><Table></Table></RadioInfo>"

        assertNull(songText(icy(document)))
        assertNull(songText(icy(" <title>So What</title>\n")))
        assertNull(songText(Metadata(id3("TIT2", document))))
        assertEquals(
            "Miles Davis",
            songText(Metadata(id3("TPE1", "Miles Davis"), id3("TIT2", document))),
        )
        assertEquals("<3 - So What", songText(icy("<3 - So What")))
        assertEquals("So What <live>", songText(icy("So What <live>")))
    }

    /**
     * The XML document of the Dalet playout system, which Bauer Media's Portuguese stations send in
     * place of the song, gives the song from its artist and title, from ICY or ID3, as an ICY
     * "Artist - Title" does.
     */
    @Test
    fun theSongInADaletDocumentIsSongInformation() {
        val document = dalet(daletSong("Snow Patrol", " Chasing\u202E\n Cars "))

        assertEquals("Snow Patrol - Chasing Cars", songText(icy(document)))
        assertEquals("Snow Patrol - Chasing Cars", songText(Metadata(id3("TIT2", document))))
        assertEquals(
            "Simon & Garfunkel - The Boxer",
            songText(icy(dalet(daletSong("Simon &amp; Garfunkel", "The Boxer")))),
        )
    }

    /** When the Dalet artist or title is missing or blank, the lead artist and the song name. */
    @Test
    fun aDaletDocumentFallsBackToTheLeadArtistAndTheSongName() {
        val lead =
            "<DB_LEAD_ARTIST_NAME>Snow Patrol</DB_LEAD_ARTIST_NAME>" +
                "<DB_SONG_NAME>Chasing Cars</DB_SONG_NAME>"
        val artistAlone = "<DB_DALET_ARTIST_NAME>Snow</DB_DALET_ARTIST_NAME>"

        assertEquals("Snow Patrol - Chasing Cars", songText(icy(dalet(lead))))
        assertEquals("Snow Patrol - Chasing Cars", songText(icy(dalet(artistAlone + lead))))
        assertEquals(
            "Snow Patrol - Chasing Cars",
            songText(icy(dalet(daletSong(" ", "Cars") + lead))),
        )
        assertNull(songText(icy(dalet(artistAlone))))
    }

    /** A Dalet document without a song, as between songs or for an ad, is not song information. */
    @Test
    fun aDaletDocumentWithoutASongIsNotSongInformation() {
        assertNull(songText(icy(dalet(""))))
        assertNull(songText(icy(dalet("<DB_ALBUM_NAME>Eyes Open</DB_ALBUM_NAME>"))))
        assertNull(
            songText(icy(dalet(daletSong(" ", "") + "<DB_LEAD_ARTIST_NAME/><DB_SONG_NAME/>"))),
        )
    }

    /** A document that does not parse gives no song, and nothing goes wrong. */
    @Test
    fun aMalformedDaletDocumentIsNotSongInformation() {
        val title = "<DB_DALET_TITLE_NAME>Chasing Cars</DB_DALET_TITLE_NAME>"

        assertNull(songText(icy(dalet("<DB_DALET_ARTIST_NAME>Snow Patrol</DB_SONG_NAME>$title"))))
        assertNull(songText(icy(dalet(daletSong("Snow <b>Patrol</b>", "Chasing Cars")))))
        assertNull(songText(icy(dalet(daletSong("Snow&nbsp;Patrol", "Chasing Cars")))))
        assertNull(songText(icy(dalet(daletSong("Snow Patrol", "Cars")).substringBefore("Cars"))))
        assertNull(songText(icy("<a:b>${daletSong("Snow Patrol", "Chasing Cars")}</a:b>")))
    }

    /**
     * docs/quality.md, untrusted data: no entity that a document type declaration declares is
     * expanded, so a document holding one gives no song; a plain one with a declaration still does.
     */
    @Test fun aDocumentTypeDeclarationIsNotProcessed() = assertDocumentTypesAreNotProcessed()

    /** As [aDocumentTypeDeclarationIsNotProcessed], with Android 10's parser. */
    @Test
    @Config(sdk = [29])
    fun aDocumentTypeDeclarationIsNotProcessedOnAndroid10() = assertDocumentTypesAreNotProcessed()

    private fun assertDocumentTypesAreNotProcessed() {
        val song = daletSong("Snow Patrol", "Chasing Cars")
        // Each entity holds ten of the one before it: the last would be two billion characters.
        val laughs =
            "<!DOCTYPE RadioInfo [<!ENTITY a0 \"ha\">" +
                (1..9).joinToString("") { "<!ENTITY a$it \"${"&a${it - 1};".repeat(10)}\">" } +
                "]>"
        val entities =
            "<!DOCTYPE RadioInfo [<!ENTITY artist \"Snow Patrol\">" +
                "<!ENTITY file SYSTEM \"file:///etc/hosts\">]>"

        assertNull(
            songText(icy("$entities<RadioInfo>${daletSong("&artist;", "Cars")}</RadioInfo>")),
        )
        assertNull(songText(icy("$entities<RadioInfo>${daletSong("&file;", "Cars")}</RadioInfo>")))
        assertNull(songText(icy("$laughs<RadioInfo>${daletSong("&a9;", "Cars")}</RadioInfo>")))
        assertEquals(
            "Snow Patrol - Chasing Cars",
            songText(icy("$entities<RadioInfo>$song</RadioInfo>")),
        )
    }

    /** docs/quality.md, untrusted data: control and direction characters are removed. */
    @Test
    fun controlAndDirectionCharactersAreRemoved() {
        val hostile = "Miles\u0000 Davis\u202E - So\u0007 What\u2066\n"

        assertEquals("Miles Davis - So What", songText(icy(hostile)))
    }

    /** docs/data.md, caps: song information is cut to 500 characters. */
    @Test
    fun songInformationIsCappedAt500Characters() {
        val long = "a".repeat(400) + " - " + "b".repeat(400)

        assertEquals(500, songText(icy(long))!!.length)
        assertEquals(
            500,
            songText(Metadata(id3("TPE1", "a".repeat(600)), id3("TIT2", "b")))!!.length,
        )
    }

    /** Each of ID3's values is checked, and so is the text they make together. */
    @Test
    fun hostileId3ValuesAreChecked() {
        val artist = "\u202E\uD800Miles\u0085Davis\u0000"
        val metadata = Metadata(id3("TPE1", artist), id3("TIT2", "\u2066\u200F"))

        assertEquals("Miles Davis", songText(metadata))
    }

    /**
     * A title of 12 MB in a stream's ID3 tag (docs/data.md, caps and time-outs) is read only as far
     * as its 500 characters need: song information arrives on the main thread, and cleaning the
     * whole title would take over 400 MB and a quarter of a second there. The title starts as
     * markup does, so the test of markup reads it too, at its two ends alone. The bytes this thread
     * allocates are counted after a short title has loaded the classes the cleaning uses.
     */
    @Test
    fun aHugeTitleIsReadOnlyAsFarAsItsCapNeeds() {
        val title = "<" + "a".repeat(12 * 1024 * 1024)
        val metadata = Metadata(id3("TPE1", "Miles Davis"), id3("TIT2", title))
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        songText(Metadata(id3("TPE1", "Miles Davis"), id3("TIT2", "So What")))

        val text =
            withinProcessorTime(HUGE_TITLE_SECONDS) {
                val before = threads.currentThreadAllocatedBytes
                val text = songText(metadata)
                val allocated = threads.currentThreadAllocatedBytes - before
                assertTrue(
                    "Cleaning a title of ${title.length} characters allocated $allocated bytes",
                    allocated < HUGE_TITLE_BYTES,
                )
                text
            }

        assertEquals("Miles Davis - <" + "a".repeat(485), text)
    }

    /**
     * A Dalet document of 12 MB is parsed only as far as a title is read for its cap: the song at
     * its start is found, without reading on; a song after its first 8,032 UTF-16 units is not.
     */
    @Test
    fun aHugeDaletDocumentIsReadOnlyAsFarAsTheCapNeeds() {
        val filler = "<DB_ALBUM_NAME>" + "a".repeat(12 * 1024 * 1024) + "</DB_ALBUM_NAME>"
        val song = daletSong("Snow Patrol", "Chasing Cars")
        val songFirst = icy(dalet(song + filler))
        val songLast = icy(dalet(filler + song))
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        songText(icy(dalet(song)))

        withinProcessorTime(HUGE_TITLE_SECONDS) {
            val before = threads.currentThreadAllocatedBytes
            assertEquals("Snow Patrol - Chasing Cars", songText(songFirst))
            assertNull(songText(songLast))
            val allocated = threads.currentThreadAllocatedBytes - before
            assertTrue(
                "Reading two documents of 12 MB allocated $allocated bytes",
                allocated < HUGE_TITLE_BYTES,
            )
        }
    }

    private fun icy(title: String) = Metadata(IcyInfo(ByteArray(0), title, null))

    /**
     * A Dalet document as Bauer Media's Portuguese stations send it, with [fields] in its table.
     */
    private fun dalet(fields: String) =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><RadioInfo><Table>$fields</Table></RadioInfo>"

    private fun daletSong(artist: String, title: String) =
        "<DB_DALET_ARTIST_NAME>$artist</DB_DALET_ARTIST_NAME>" +
            "<DB_DALET_TITLE_NAME>$title</DB_DALET_TITLE_NAME>"

    private fun id3(id: String, value: String) =
        TextInformationFrame(id, null, ImmutableList.of(value))

    private companion object {
        /**
         * The bounds on cleaning a 12 MB title: it takes about 0.3 MB and a millisecond of
         * processor time on a recent Mac, so these are over ten times that (docs/testing.md, limits
         * on time).
         */
        const val HUGE_TITLE_BYTES = 4L * 1024 * 1024
        const val HUGE_TITLE_SECONDS = 0.05
    }
}
