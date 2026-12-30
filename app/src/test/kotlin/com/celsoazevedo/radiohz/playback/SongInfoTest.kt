package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.PrivFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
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

    /**
     * iHeart's fields: the artist and title of both of its layouts, whatever quotes or addresses
     * they hold, and no song for an advert or the station's own name.
     */
    @Test
    fun iHeartsFieldsGiveTheSong() {
        val art = "amgArtworkURL=\"https://i.iheart.com/v3/catalog/track/1\" length=\"00:03:05\""

        assertEquals(
            "Zara Larsson - Midnight Sun",
            songText(icy("Zara Larsson - text=\"Midnight Sun\" song_spot=\"M\" TPID=\"1\" $art")),
        )
        assertEquals(
            "A-ha - The \"Take On\" Song",
            songText(icy("A-ha - text=\"The \"Take On\" Song\" song_spot=\"M\" $art")),
        )
        assertEquals("Flood", songText(icy(" - text=\"Flood\" song_spot=\"M\" $art")))
        val second = "title=\"Flood\",artist=\"Jars of Clay\",url=\"song_spot=\"F\" $art\""
        assertEquals("Jars of Clay - Flood", songText(icy(second)))
        assertEquals("Jars of Clay - Flood", songText(icy(second.replace("=\"F", "=\\\"F"))))

        for (other in
            listOf(
                "LA's #1 Hit Music Station - text=\"102.7 KIIS FM\" song_spot=\"T\" length=\"0\"",
                " - text=\"Spot Block End\" length=\"00:00:00\" show=\"\"",
                " - text=\"AE27TXT Alter Ego\" song_spot=\"F\" length=\"00:01:00\"",
                second.replace("=\"F", "=\"T"),
                "title=\"9002533 CHR AFTER B\",artist=\"null\",url=\"song_spot=\"F\" $art\"",
            )) {
            assertEquals(other, "", songText(icy(other)))
        }
        assertEquals("Read My text=\"Hi\"", songText(icy("Read My text=\"Hi\"")))
    }

    /** In HLS, a frame beside the song says that it is an advert or the station's own name. */
    @Test
    fun aMarkerBesideTheSongInId3SaysItIsNone() {
        val title = id3("TIT2", "iHeart80s TOH")
        val spot = "song_spot=\"T\" length=\"00:00:10\""

        assertEquals("", songText(Metadata(title, UrlLinkFrame("WXXX", "URL", spot))))
        assertEquals("", songText(Metadata(title, id3("TXXX", spot, "URL"))))
        assertEquals("", songText(Metadata(id3("TXXX", "ad", "cue_type"), title)))
        assertEquals("iHeart80s TOH", songText(Metadata(id3("TXXX", "track", "cue_type"), title)))
        assertEquals("iHeart80s TOH", songText(Metadata(id3("TXXX", "ad", "other"), title)))
        assertEquals(
            "iHeart80s TOH",
            songText(Metadata(title, UrlLinkFrame("WXXX", "URL", spot.replace("T\"", "M\"")))),
        )
        assertNull(songText(Metadata(id3("TXXX", "ad", "cue_type"))))
        // Only a link of the stream's own, and only iHeart's field, not one whose name ends so.
        assertEquals("iHeart80s TOH", songText(Metadata(title, UrlLinkFrame("WCOM", null, spot))))
        assertEquals("iHeart80s TOH", songText(Metadata(title, id3("TXXX", "x$spot", "URL"))))
    }

    /** iHeart's `F` is a song in HLS, as in ICY, only with an artist: a promotion has none. */
    @Test
    fun iHeartsPromotionInHlsIsNoSong() {
        val fields = UrlLinkFrame("WXXX", "URL", "song_spot=\"F\" length=\"00:01:00\"")
        val title = id3("TIT2", "AE27TXT Alter Ego Text Sw Mon B")

        assertEquals("", songText(Metadata(title, id3("TPE1", " "), fields)))
        assertEquals("", songText(Metadata(title, id3("TPE1", "null"), fields)))
        assertEquals("", songText(Metadata(title, fields)))
        assertEquals(
            "Drake - Hold On",
            songText(Metadata(id3("TPE1", "Drake"), id3("TIT2", "Hold On"), fields)),
        )
    }

    /** `TIT1`, where the stations of RTL 102.5 send the song, counts only without the others. */
    @Test
    fun tit1IsTheSongWhenTheTagHasNoOther() {
        val group = id3("TIT1", "X AMBASSADORS - Y.O.T.H.")

        assertEquals("X AMBASSADORS - Y.O.T.H.", songText(Metadata(group)))
        assertEquals("", songText(Metadata(id3("TIT1", " "))))
        assertEquals("So What", songText(Metadata(group, id3("TIT2", "So What"))))
        assertEquals("Miles Davis", songText(Metadata(id3("TPE1", "Miles Davis"), group)))
    }

    /** Text with nothing to read is no song; a letter, digit or symbol of any script is one. */
    @Test
    fun textWithNothingToReadIsEmpty() {
        for (nothing in
            listOf(" - ", "-", "_", "*** ", "?????? ???", "\uFFFD\uFFFD", "${Char(0x2013)}")) {
            assertEquals(nothing, "", songText(icy(nothing)))
        }
        for (song in listOf("!!!3", "\u00F7", "\u2665", "\u0660", "\uD83D\uDD25")) {
            assertEquals(song, songText(icy(song)))
        }
    }

    /**
     * Bauer Media's stations, told by the address beside the title, send the title first: the
     * artist is what follows the last " - ". Others keep their order, and a document its own.
     */
    @Test
    fun bauersTitleAndArtistAreSwapped() {
        val document = "https://listenapi.planetradio.co.uk/api9.2/eventdata/441018488"

        // Every spelling of the address that is taken for a document's is the server's here too.
        val server = "https://listenapi.planetradio.co.uk"
        for (spelling in
            listOf(
                document,
                " $document ",
                document.replace(server, "HTTPS://LISTENAPI.PLANETRADIO.CO.UK"),
                document.replace(server, "$server:443"),
            )) {
            val metadata = icy("Dreams - Fleetwood Mac", spelling)
            assertEquals(spelling, "Fleetwood Mac - Dreams", songText(metadata))
            assertEquals(spelling.trim(), songArtworkAddress(metadata))
        }
        assertEquals(
            "Gabriele Bagnati - Beethoven - Fur Elise",
            songText(icy("Beethoven - Fur Elise - Gabriele Bagnati", document)),
        )
        assertEquals("Dreams", songText(icy("Dreams", document)))
        assertEquals("", songText(icy("AD 4", document)))
        assertEquals(
            "Snow Patrol - Chasing Cars",
            songText(icy(dalet(daletSong("Snow Patrol", "Chasing Cars")), document)),
        )
        assertEquals(
            "Dreams - Fleetwood Mac",
            songText(icy("Dreams - Fleetwood Mac", "https://planetradio.example/")),
        )
    }

    /** United Music's fields: nine start with the artist, eleven, which keep changing, do not. */
    @Test
    fun unitedMusicsFieldsGiveTheSong() {
        val times = "2026-12-29T21:13:26~2026-12-29T21:16"

        assertEquals(
            "Muse - Hush",
            songText(icy("Muse~Hush~The Wow!~2026~~231~$times~Virgin Radio")),
        )
        for (played in listOf("00~Virgin Radio Classic~154.14", "30~Virgin Radio Classic~184.12")) {
            assertEquals(
                "Dire Straits - Romeo And Juliet",
                songText(icy("Romeo And Juliet~Dire Straits~~1980~~337~$times:$played~5a332096")),
            )
        }
        assertEquals("", songText(icy("Virgin Radio Classic~~~~~2~$times~Virgin Radio~.37~5d38")))
        val other = "a~b~c~d~e~f~g~h~i"
        assertEquals(other, songText(icy(other)))
    }

    /** RDS's fields: the title before the artist, and no song for what it plays between songs. */
    @Test
    fun rdssFieldsGiveTheSong() {
        val id = "96783959-8129-446c-a20c-36fb8b3d20d4"

        assertEquals("U2 - One", songText(icy("Song*One*U2*1992*$id")))
        assertEquals("", songText(icy("Link*Liner 11*La tua oasi**$id")))
        assertEquals(
            "Marco Mengoni - Due Vite",
            songText(Metadata(id3("TIT2", "Due Vite * Marco Mengoni * 1615587"))),
        )
        assertEquals("", songText(icy("LINK * 2242328")))
        for (between in
            listOf("LINK * -1", "AD_BREAK * 158084283", "SPOT * 100% Grandi Successi * -1")) {
            assertEquals(between, "", songText(Metadata(id3("TIT2", between))))
        }
        for (other in
            listOf(
                "F*** You * Lily * 99",
                "One * U2",
                "*NSYNC - Bye Bye Bye",
                "Queen - Bohemian Rhapsody *Live* 1986",
                "Queen - Radio Ga Ga * Live Aid * 1985",
                "Show * Guest * 20261229",
                "Artist*Title*1615587",
                "Link*Park*2000",
            )) {
            assertEquals(other, songText(icy(other)))
        }
    }

    /** Hotmix's number, letter and ID after the song; other text between bars stays. */
    @Test
    fun hotmixsFieldsAreDropped() {
        val id = "d1f39c30-5e23-4710-9489-6277394ce537"

        assertEquals("ABBA - Money", songText(icy("ABBA - Money || 4109 || S || $id")))
        assertEquals("ABBA - Money", songText(icy("ABBA - Money ||  || S || $id")))
        assertEquals("Song || A || B || C", songText(icy("Song || A || B || C")))
    }

    @Test
    fun aJsonAnswerIsNoSong() {
        assertEquals("", songText(icy("{\"status\":1,\"message\":\"Ok\"}\r\n0\r\n\r\n")))
        assertEquals("{A} - So What", songText(icy("{A} - So What")))
    }

    /** Entities and escapes are decoded once, before the text is cleaned. */
    @Test
    fun entitiesAndEscapesAreDecoded() {
        assertEquals("Hall & Oates - \u041C", songText(icy("Hall &amp; Oates - &#1052;")))
        assertEquals("Rock & Roll", songText(icy("Rock&nbsp;&#x26;&nbsp;Roll")))
        assertEquals("&lt;b>", songText(icy("&amp;lt;b&gt;")))
        assertEquals("AC/DC & \"Hell\"", songText(icy("AC\\/DC \\u0026 \\\"Hell\\\"")))
        assertEquals("AB\uD83D\uDD25", songText(icy("A&#8238;&#7;\\u202eB\\ud83d\\udd25")))
        for (other in listOf("Salt&Pepa; C&A", "&#99999999; &#1114112;", "C:\\users \\uZZZZ")) {
            assertEquals(other, songText(icy(other)))
        }
    }

    /** A web form's encoding is undone only where no space tells the text is not in it. */
    @Test
    fun aWebFormsEncodingIsUndone() {
        assertEquals(
            "Shepherd's Chapel - Live event",
            songText(icy("Shepherd%27s+Chapel+-+Live+event")),
        )
        assertEquals("A 100% - B", songText(icy("A+100%+-+B")))
        for (other in listOf("Florence + The Machine - 100%25", "Me+You", "A +-+ B")) {
            assertEquals(other, songText(icy(other)))
        }
    }

    /** UTF-8 read as ISO-8859-1 and encoded again, from ICY and ID3; right text is left. */
    @Test
    fun textEncodedTwiceIsDecodedAgain() {
        for (text in listOf("São Paulo", "郑欣宜 - 小夜灯", "Ayrılık Rüzgarı")) {
            val twice = String(text.toByteArray(), Charsets.ISO_8859_1)
            assertEquals(text, songText(icy(twice)))
            assertEquals(text, songText(Metadata(id3("TIT2", twice))))
            assertEquals(text, songText(icy(text)))
        }
        assertEquals("Ã - Â", songText(icy("Ã - Â")))
    }

    /** What an artist or a title not sent leaves behind; a hyphen that touches a word stays. */
    @Test
    fun looseHyphensAreDropped() {
        assertEquals("Orquesta - MI CUERPO", songText(icy(" - Orquesta - MI CUERPO")))
        assertEquals("Live broadcast", songText(icy("- - Live broadcast - -")))
        assertEquals("-Fito Paez - Bailando-", songText(icy("-Fito Paez - Bailando-")))
    }

    /** What some software puts after the song; a time that is not 0:00 may be a title. */
    @Test
    fun whatFollowsTheSongIsDropped() {
        assertEquals("Adele - Hello", songText(icy("Adele - Hello §6246621")))
        assertEquals("Fourplay - Carmel", songText(icy("Fourplay - Carmel - 0:00")))
        assertEquals("Mine - Simdi", songText(icy("Mine - Simdi.WAV")))
        for (other in
            listOf("JAY-Z - 4:44", "A - B §2 live", "Theme.mp3 player", "A - B - 10:00")) {
            assertEquals(other, songText(icy(other)))
        }
    }

    /** The markers of adverts, each the whole text, and the two sentences; not a title's words. */
    @Test
    fun anAdvertsMarkerIsNoSong() {
        for (marker in
            listOf(
                "AD 4",
                "STOP ADBREAK 3",
                "AIS_AD_BREAK",
                "AIS_BREAK_ID_2538_STOP",
                "AD_START",
                "Vip-Radios.fm - start_ad_break",
                "ADWTAG_250000_0",
                "ADINJECT_LENGTH_48000",
                "- Advertisement",
                "ad|main - Commercial Break -",
                "Asset Stop 00:00 2026-12-29T20:59:49.503Z",
                "Airtime - offline",
                "Empty playlist",
                "181.FM - THIS STATION WILL CONTINUE AFTER THIS BREAK",
                "ADWTAG_60000 - Big R Radio - We'll Be Right Back After This Message",
            )) {
            assertEquals(marker, "", songText(icy(marker)))
        }
        assertEquals("Yerin Baek - Xmas", songText(icy("ADWTAG_205000 - Yerin Baek - Xmas")))
        for (other in
            listOf(
                "AD 1000 - Rome",
                "Queen - I Want To Break Free",
                "KissFM - Publicitate",
                "*** Nachrichten",
            )) {
            assertEquals(other, songText(icy(other)))
        }
    }

    /** Words for a song or an artist not known, whole; and "Now playing:" before the song. */
    @Test
    fun placeholdersAreDropped() {
        for (nothing in
            listOf("Unknown", "unknown - Unknown", "No Artist - Track4", "N/A", "Now Playing:")) {
            assertEquals(nothing, "", songText(icy(nothing)))
        }
        assertEquals("", songText(icy("Now Playing info goes here")))
        assertEquals("No Hell To Pay", songText(icy("Unknown Artist - No Hell To Pay")))
        assertEquals("Djo - End", songText(icy("Now Playing: Djo - End")))
        for (other in listOf("Jacob Banks - Unknown", "Unknown Pleasures", "Track 5")) {
            assertEquals(other, songText(icy(other)))
        }
    }

    /**
     * docs/quality.md, untrusted data: texts made to be slow or to break a rule take no longer than
     * any other of their length.
     */
    @Test
    fun hostileTextsAreReadInLittleTime() {
        val parts =
            listOf(
                "&#1",
                "\\u00",
                "\" a",
                "text=\"\" ",
                " - ",
                "~",
                "*",
                "||",
                "- ",
                "%",
                "Ã",
                "ad ",
            )
        songText(icy("So What"))
        for (part in parts) {
            val text = part.repeat(200_000)
            withinProcessorTime(HOSTILE_TEXT_SECONDS) {
                songText(icy(text))
                songText(icy("title=\"$text"))
                songText(Metadata(id3("TIT2", "A"), id3("TXXX", text, "URL")))
            }
        }
    }

    /**
     * Only the first frames of a tag are read, as for the picture's address: a title after them is
     * not.
     */
    @Test
    fun onlyTheFirstFramesOfATagAreRead() {
        val other = id3("TXXX", "524V", "cart")
        val title = id3("TIT2", "So What")

        assertEquals("So What", songText(Metadata(List(MAX_FRAMES - 1) { other } + title)))
        assertNull(songText(Metadata(List(MAX_FRAMES) { other } + title)))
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

    private fun icy(title: String, url: String? = null) =
        Metadata(IcyInfo(ByteArray(0), title, url))

    /**
     * A Dalet document as Bauer Media's Portuguese stations send it, with [fields] in its table.
     */
    private fun dalet(fields: String) =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><RadioInfo><Table>$fields</Table></RadioInfo>"

    private fun daletSong(artist: String, title: String) =
        "<DB_DALET_ARTIST_NAME>$artist</DB_DALET_ARTIST_NAME>" +
            "<DB_DALET_TITLE_NAME>$title</DB_DALET_TITLE_NAME>"

    private fun id3(id: String, value: String, description: String? = null) =
        TextInformationFrame(id, description, ImmutableList.of(value))

    private companion object {
        /**
         * The bounds on cleaning a 12 MB title: it takes about 0.3 MB and a millisecond of
         * processor time on a recent Mac, so these are over ten times that (docs/testing.md, limits
         * on time).
         */
        const val HUGE_TITLE_BYTES = 4L * 1024 * 1024
        const val HUGE_TITLE_SECONDS = 0.05

        /** Three texts of up to 1.6 million characters take a few milliseconds there. */
        const val HOSTILE_TEXT_SECONDS = 0.5
    }
}
