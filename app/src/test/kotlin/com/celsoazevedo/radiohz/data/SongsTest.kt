package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/data.md, history: song information without the station's own parts at its ends, split at the
 * first " - ", keeping the text.
 */
class SongsTest {
    @Test
    fun songInformationIsSplitAtTheFirstSeparator() {
        assertEquals(
            Song("Miles Davis - So What - Live", "Miles Davis", "So What - Live"),
            heard("Miles Davis - So What - Live"),
        )
    }

    @Test
    fun textThatCannotBeSplitKeepsOnlyTheText() {
        assertEquals(Song("Jingle", null, null), heard("Jingle"))
        assertEquals(Song("- Title", null, null), heard(" - Title"))
        assertEquals(Song("Artist -", null, null), heard("Artist - "))
        assertEquals(Song("Artist-Title", null, null), heard("Artist-Title"))
    }

    @Test
    fun blankSongInformationIsNoSong() {
        assertNull(heard(null))
        assertNull(heard(""))
        assertNull(heard(" \t\u202E "))
    }

    /** Song information that shows nothing is no song, so no blank song is kept in Tracks. */
    @Test
    fun songInformationWithNothingVisibleIsNoSong() {
        assertNull(heard("\u200B\u2060\uFEFF"))
        assertNull(heard("\uDB40\uDC41\uDB40\uDC42 \u3164"))
        assertNull(heard("\u0301 \u200D"))
    }

    @Test
    fun songInformationIsCheckedAndCappedAsUntrustedText() {
        assertEquals(Song("A - B", "A", "B"), heard("A\u202E\u0007 -\n B"))
        assertEquals(500, heard("x".repeat(600))!!.text.length)
    }

    /**
     * A station that sends "Song by Artist - Station on site": the slogan is not the song's title,
     * and "Song by Artist" is not split at " by ", since a title may hold the word.
     */
    @Test
    fun aSloganAfterTheSongIsDropped() {
        assertEquals(
            Song("Stand by Me by Ben E. King", null, null),
            heard("Stand by Me by Ben E. King - Harbour Jazz on harbourjazz.example"),
        )
    }

    /** The station's whole name, without case, spacing or punctuation, in a first or last part. */
    @Test
    fun aPartWithTheStationsNameIsDropped() {
        val song = Song("Miles Davis - So What", "Miles Davis", "So What")
        for (sent in
            listOf(
                "Miles Davis - So What - Harbour Jazz",
                "HARBOUR JAZZ - Miles Davis - So What",
                "Miles Davis - So What - Now on Harbour Jazz!",
                "Miles Davis - So What - HarbourJazz Bristol",
                "Miles Davis - So What - harbour-jazz.",
                "Miles Davis - So What - The best of jazz since 1990 on Harbour Jazz Radio",
            )) {
            assertEquals(sent, song, heard(sent))
        }
        val names =
            mapOf(
                "Miles Davis - So What - RADIO-PARADISE." to "Radio Paradise",
                "RadioParadise.com - Miles Davis - So What" to "Radio Paradise",
                "Miles Davis - So What - Heart London" to "Heart London",
                "Miles Davis - So What - Antenne Bayern" to "Antenne Bayern",
            )
        for ((sent, name) in names) {
            assertEquals(sent, song, songOf(sent, name, ""))
        }
    }

    /**
     * A part that is the station's name and nothing more is dropped only when at least two parts
     * are left: a song of one part keeps it, and so loses no artist or title. Web addresses still
     * go, from each end up to the first part kept.
     */
    @Test
    fun aPartThatIsTheNameAloneNeedsTwoPartsLeft() {
        val kept =
            listOf(
                "Harbour Jazz - So What",
                "So What - HARBOUR JAZZ",
                "HarbourJazz - So What",
                "Harbour Jazz - www.harbourjazz.example - So What",
            )
        for (sent in kept) {
            assertEquals(sent, sent, heard(sent)!!.text)
        }
        assertEquals(
            Song("Harbour Jazz - So What", "Harbour Jazz", "So What"),
            heard("Harbour Jazz - So What - www.harbourjazz.example"),
        )
        assertEquals(
            Song(
                "Harbour Jazz - So What - Now on Harbour Jazz!",
                "Harbour Jazz",
                "So What - Now on Harbour Jazz!",
            ),
            heard("https://harbourjazz.example - Harbour Jazz - So What - Now on Harbour Jazz!"),
        )
    }

    /**
     * A part that holds the station's name and more besides is also dropped only when at least two
     * parts are left, since a title may hold the name ("Sweet Dreams (Are Made of This)"); a web
     * address in it still drops it.
     */
    @Test
    fun aPartWithTheNameAndMoreIsKeptWithOnePartLeft() {
        for (sent in listOf("So What - Now on Harbour Jazz!", "Harbour Jazz Bristol - So What")) {
            assertEquals(sent, sent, heard(sent)!!.text)
        }
        assertEquals(
            Song("So What", null, null),
            heard("So What - Harbour Jazz on harbourjazz.example"),
        )
    }

    /**
     * Many stations are named after an artist or a song: the name sent with the one part beside it
     * is the song's, not the station's.
     */
    @Test
    fun aStationNamedAfterAnArtistOrASongKeepsIt() {
        val kept =
            mapOf(
                "Pink Floyd" to "Pink Floyd - Comfortably Numb",
                "Depeche Mode" to "Depeche Mode - Enjoy the Silence",
                "Hotel California" to "Eagles - Hotel California",
                "Stairway to Heaven" to "Led Zeppelin - Stairway to Heaven",
                "Capital Radio" to "The Clash - Capital Radio",
                "Radio Nowhere" to "Bruce Springsteen - Radio Nowhere",
                "Sweet Dreams" to "Eurythmics - Sweet Dreams (Are Made of This)",
                "Hotel California" to "Eagles - Hotel California (Live)",
            )
        for ((name, sent) in kept) {
            val (artist, title) = sent.split(" - ")
            assertEquals(name, Song(sent, artist, title), songOf(sent, name, ""))
        }
        assertEquals(
            Song("Comfortably Numb - Pink Floyd", "Comfortably Numb", "Pink Floyd"),
            songOf("Comfortably Numb - Pink Floyd", "Pink Floyd", ""),
        )
    }

    /** A web address that starts as one, or holds the station's website's host, at either end. */
    @Test
    fun aPartWithAWebAddressIsDropped() {
        val song = Song("Miles Davis - So What", "Miles Davis", "So What")
        for (sent in
            listOf(
                "Miles Davis - So What - www.jazzstreams.example",
                "https://jazzstreams.example/live - Miles Davis - So What",
                "Miles Davis - So What - Visit http://jazz.example",
                "Miles Davis - So What - listen at harbourjazz.example",
                "Miles Davis - So What - stream.harbourjazz.example/live",
                "Miles Davis - So What - WWW.HARBOURJAZZ.EXAMPLE.",
                "harbourjazz.example/app - Miles Davis - So What",
            )) {
            assertEquals(sent, song, heard(sent))
        }
    }

    /**
     * An address set off after the song goes alone, and the title stays: after asterisks or bars,
     * or in the brackets at the end. A slogan with its address still goes whole.
     */
    @Test
    fun anAddressSetOffAfterTheSongLeavesTheTitle() {
        val song = Song("Miles Davis - So What", "Miles Davis", "So What")
        for (sent in
            listOf(
                "Miles Davis - So What *** www.jazzstreams.example *** Call us",
                "Miles Davis - So What || https://jazz.example",
                "Miles Davis - So What (harbourjazz.example)",
                "Miles Davis - So What {+info: www.jazz.example} [harbourjazz.example]",
                "Miles Davis - So What - Harbour Jazz (harbourjazz.example)",
            )) {
            assertEquals(sent, song, heard(sent))
        }
        for (kept in
            listOf(
                "Miles Davis - So What (other.example)",
                "Miles Davis - So What *** Live",
                "(www.jazz.example)",
            )) {
            assertEquals(kept, kept, heard(kept)!!.text)
        }
        assertEquals(
            Song("So What", null, null),
            heard("So What - Harbour Jazz (www.jazz.example)"),
        )
    }

    /**
     * The station's whole name and a colon before an artist and a title go. A name of one word may
     * be the song's composer, and a longer name is not the station's.
     */
    @Test
    fun theStationsNameAndAColonBeforeTheSongAreDropped() {
        val song = Song("Fast Boy - Music Sounds", "Fast Boy", "Music Sounds")

        assertEquals(song, songOf("VOX FM: Fast Boy - Music Sounds", "Vox FM ", ""))
        assertEquals(song, songOf("VOX FM: VOX FM: Fast Boy - Music Sounds", "VOX FM", ""))
        for ((name, sent) in
            listOf(
                "VOX FM" to "VOX FM: Music Sounds",
                "Mozart" to "Mozart: Requiem - Karl Böhm",
                "Frédéric Chopin Radio" to "Frédéric Chopin: Nocturne - Rubinstein",
                "" to ": A - B",
            )) {
            assertEquals(sent, sent, songOf(sent, name, "")!!.text)
        }
    }

    /** A song built again from its own text is the same song, whatever one rule brings out. */
    @Test
    fun aSongBuiltAgainIsTheSameSong() {
        for (sent in
            listOf(
                "www.a.example - Harbour Jazz: Miles Davis - So What (www.b.example)",
                "Harbour Jazz: www.a.example - Harbour Jazz: Miles Davis - So What",
                "Miles Davis - So What (www.a.example) || www.b.example (www.c.example)",
                // What may not start a text, after the colon that comes off with the name.
                "Harbour Jazz:\u200DMiles Davis - So What",
                "Harbour Jazz: \uFE0FMiles Davis - So What",
            )) {
            val song = heard(sent)
            assertEquals(sent, "Miles Davis - So What", song!!.text)
            assertEquals(sent, song, heard(song.text))
        }
    }

    /** The station's parts go from both ends, and so do several in a row at one end. */
    @Test
    fun theStationsPartsAtBothEndsAreDropped() {
        val song = Song("Miles Davis - So What", "Miles Davis", "So What")

        assertEquals(song, heard("Harbour Jazz - Miles Davis - So What - harbourjazz.example"))
        assertEquals(song, heard("Harbour Jazz - www.harbourjazz.example - Miles Davis - So What"))
        assertEquals(song, heard("Miles Davis - So What - Harbour Jazz - www.harbourjazz.example"))
    }

    /**
     * Only a first or a last part can be the station's: one between two kept parts is the song's.
     */
    @Test
    fun aPartBetweenTheSongsPartsIsKept() {
        assertEquals(
            Song(
                "Miles Davis - Live on Harbour Jazz - So What",
                "Miles Davis",
                "Live on Harbour Jazz - So What",
            ),
            heard("Miles Davis - Live on Harbour Jazz - So What"),
        )
    }

    /**
     * Song information is never dropped whole: when every part is the station's, or the rest shows
     * nothing, all is kept.
     */
    @Test
    fun songInformationThatIsAllTheStationsIsKept() {
        assertEquals(Song("Harbour Jazz", null, null), heard("Harbour Jazz"))
        assertEquals(
            Song(
                "Harbour Jazz - www.harbourjazz.example",
                "Harbour Jazz",
                "www.harbourjazz.example",
            ),
            heard("Harbour Jazz - www.harbourjazz.example"),
        )
        assertEquals(
            songOf("Harbour Jazz - \u0301\u200D", "", ""),
            heard("Harbour Jazz - \u0301\u200D"),
        )
    }

    /**
     * A name of one word, or with fewer than two words of four letters or digits, is a word of many
     * songs and never counts.
     */
    @Test
    fun aNameTooShortOrTooCommonNeverCounts() {
        val kept =
            mapOf(
                "Radio" to "Queen - Radio Ga Ga",
                "FM" to "Al Stewart - Year of the Cat - FM",
                "Kiss" to "Seal - Kiss from a Rose",
                "Heart" to "Blondie - Heart of Glass",
                "Kiss FM" to "Seal - Kiss from a Rose - Kiss FM",
                "The Bridge" to "Elton John - The Bridge",
                "BBC Radio 1" to "Adele - Hello - Live at BBC Radio 1",
            )
        for ((name, sent) in kept) {
            assertEquals(name, sent, songOf(sent, name, "")!!.text)
        }
    }

    /** A song that shares a word with the station, or holds its name within a longer word. */
    @Test
    fun aSongThatSharesAWordWithTheStationIsKept() {
        for (sent in
            listOf(
                "Blondie - Heart of Glass",
                "The Harbour Jazzmen - Blue Harbour",
                "Jazz Harbour Trio - Harbour Lights",
            )) {
            assertEquals(sent, sent, songOf(sent, "Heart London", "https://heart.example")!!.text)
            assertEquals(sent, sent, heard(sent)!!.text)
        }
    }

    /**
     * An artist with dots is no web address, nor is the station's host within a longer word or
     * host, nor a host that is not the station's.
     */
    @Test
    fun textLikeAWebAddressIsKept() {
        assertEquals(
            Song("will.i.am - Scream & Shout", "will.i.am", "Scream & Shout"),
            heard("will.i.am - Scream & Shout"),
        )
        for (sent in
            listOf(
                "Miles Davis - So What - harbourjazz.example.org",
                "Miles Davis - So What - myharbourjazz.example",
                "Miles Davis - So What - Awww.",
                "Miles Davis - So What - nothttp://",
            )) {
            assertEquals(sent, sent, songOf(sent, "", "https://www.harbourjazz.example/")!!.text)
        }
        assertEquals(
            "Miles Davis - So What - jazzstreams.example",
            heard("Miles Davis - So What - jazzstreams.example")!!.text,
        )
    }

    /** Without a station's name or website, nothing is dropped. */
    @Test
    fun withoutTheStationNothingIsDropped() {
        assertEquals(
            Song("Miles Davis - So What - Harbour Jazz", "Miles Davis", "So What - Harbour Jazz"),
            songOf("Miles Davis - So What - Harbour Jazz", "", ""),
        )
        assertEquals(
            "Miles Davis - So What - harbourjazz.example",
            songOf("Miles Davis - So What - harbourjazz.example", "", "")!!.text,
        )
    }

    /**
     * The player builds a song from text the stream check has cleaned, and history builds it again
     * from the song's text, so a second check must change nothing.
     */
    @Test
    fun aSongBuiltFromItsOwnTextIsTheSame() {
        val hostile =
            listOf(
                "Artist\u0085-\u2028Title",
                "\u202EArtist\u2066 - \u200FTitle\u0000",
                "a\u0301\u0302 - b" + "\u0301".repeat(10_000),
                "\uD800Artist - Title\uDFFF",
                "x - ".repeat(400),
                "\uD83D\uDC69\u200D\uD83D\uDCBB".repeat(200),
                "Harbour Jazz - Harbour Jazz - Artist - Title - www.harbourjazz.example",
                "Harbour Jazz -  - Title",
                "Harbour Jazz - \u0301\u0301 - Title - \u200D",
                "Harbour Jazz - " + "a\u0301".repeat(300) + " - www.x.example",
                "Artist - Title - " + "Harbour Jazz - ".repeat(40),
                "Harbour Jazz - Title - www.harbourjazz.example",
                "Harbour Jazz - www.harbourjazz.example - Title",
                "Harbour Jazz - Title - Harbour Jazz",
                "Harbour Jazz - Harbour Jazz - Title",
                "www.harbourjazz.example - Harbour Jazz - Title - Now on Harbour Jazz!",
                "Now on Harbour Jazz! - Title - www.harbourjazz.example",
                "Harbour Jazz Bristol - www.harbourjazz.example - Title - Harbour Jazz",
            )
        for (raw in hostile) {
            val song = heard(raw)!!
            assertEquals(raw, song, heard(song.text))
            assertTrue(raw, song.text.codePointCount(0, song.text.length) <= 500)
        }
    }

    private fun heard(raw: String?) =
        songOf(raw, "Harbour Jazz", "https://www.harbourjazz.example/")
}
