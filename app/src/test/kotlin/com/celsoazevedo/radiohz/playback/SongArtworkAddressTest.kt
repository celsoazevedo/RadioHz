package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.MetadataInputBuffer
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.image.MAX_LOGO_SIDE
import com.celsoazevedo.radiohz.data.withinProcessorTime
import com.google.common.collect.ImmutableList
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, song artwork: which address a piece of the stream's metadata gives for the
 * song's picture. The samples are metadata as stations sent it, read by the decoders the player
 * uses.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class SongArtworkAddressTest {
    /** Every sample gives the address `expected.tsv` has for it, or none. */
    @Test
    fun whatStationsSendGivesTheSongsPicture() {
        val expected =
            ArtworkSamples.text("expected.tsv")
                .lines()
                .filter { it.isNotEmpty() }
                .associate {
                    val (sample, _, address) = it.split("\t")
                    sample to address.takeIf { address != "-" }
                }
        val samples = ArtworkSamples.names().filter { it != "expected.tsv" }

        assertEquals(expected.keys, samples.toSet())
        assertEquals(expected, samples.associateWith { songArtworkAddress(decoded(it)) })
    }

    /** A plain link must be a web address that ends as a picture's file name does. */
    @Test
    fun aLinkIsAPictureOnlyByItsEnding() {
        for (picture in
            listOf(
                "http://img.example/1.jpg",
                "https://img.example/1.JPEG",
                "https://img.example/1.png?w=100&h=100",
                "https://img.example/1.webp#top",
                "https://img.example/1.gif",
            )) {
            assertEquals(picture, songArtworkAddress(icy(null, picture)))
            assertEquals(picture, songArtworkAddress(icy("A - One", " $picture ")))
            assertEquals(picture, songArtworkAddress(link("URL", picture)))
        }
        for (other in
            listOf(
                "",
                "3617027",
                "www.station.example/1.jpg",
                "//img.example/1.jpg",
                "file:///data/1.jpg",
                "http:///1.jpg",
                "https://station.example/",
                "https://station.example/?picture=1.jpg",
                "https://station.example/1.svg",
                "&artist=One&picture=1.jpg",
            )) {
            assertNull(other, songArtworkAddress(icy("A - One", other)))
            assertNull(other, songArtworkAddress(link("URL", other)))
        }
    }

    /** Only a `WXXX` link described as the stream's own link, or by a width, is read. */
    @Test
    fun aLinkForSomethingElseIsNotRead() {
        val picture = "https://img.example/1.jpg"

        assertNull(songArtworkAddress(link("Buy", picture)))
        assertNull(songArtworkAddress(link("", picture)))
        assertNull(songArtworkAddress(link(null, picture)))
        assertNull(songArtworkAddress(link("artworkURL_x", picture)))
        assertNull(songArtworkAddress(link("artworkURL_1000000000000x", picture)))
        assertNull(songArtworkAddress(Metadata(UrlLinkFrame("WORS", null, picture))))
    }

    /** A logo's path or a stand-in is not the song's, even in a field named for a picture. */
    @Test
    fun aLogoOrAStandInIsNotTheSongsPicture() {
        val names =
            listOf(
                "blank.gif",
                "blankart.jpg",
                "default.jpg",
                "Default-PlayerAlbumArt.png",
                "default_album.png",
                "placeholder.png",
                "noart.jpg",
                "no-art.jpg",
                "no_artwork.webp",
                "nocover.png",
                "no_cover_image.jpg",
                "no-image-available.jpg",
                "nocoverart.jpg",
                "noalbumart.jpg",
                "no_album_art.png",
                "no%20photo.jpg",
                "nopic.jpg",
                "missing.jpg",
                "unknown.jpg",
                "defaultcover.jpg",
                "cover_default.jpg",
            )
        for (other in
            names.map { "https://img.example/static/$it" } +
                listOf(
                    "https://station.example/logo.png",
                    "https://station.example/Logos/512/one.jpg",
                    "https://station.example/shows/7/logo",
                    "https://station.example/logo-512.jpg",
                    "http://img.example/scale.jpg?w=195&img=http%3A//img.example/blankart.jpg",
                    "http://img.example/scale.jpg?img=https%3A%2F%2Fstation.example%2Flogo.png",
                )) {
            assertNull(other, songArtworkAddress(icy(null, other)))
            assertNull(other, songArtworkAddress(link("artworkURL_640x", other)))
            assertNull(other, songArtworkAddress(icy(iheart("M", other), null)))
        }
        for (song in
            listOf(
                "https://img.example/logorama.jpg",
                "https://img.example/my-logo.jpg",
                "https://img.example/taylor-swift-blank-space.jpg",
                "https://img.example/blanket.jpg",
                "https://img.example/nocturne.jpg",
                "https://img.example/no-artist-but-a-song.jpg",
                "https://img.example/default/1.jpg",
                "https://img.example/blank-space.jpg",
                "https://img.example/blank_space_taylor_swift.jpg",
                "https://img.example/Song/600x600/blank-jones-relax-ab12c.jpg",
                "https://img.example/default-wasting-my-time-ab12c.jpg",
                "https://img.example/no-art-no-glory.jpg",
                "https://img.example/no_image_of_you.jpg",
                "https://img.example/no-1.jpg",
                "https://img.example/missing-12345.jpg",
                "https://img.example/album-cover.jpg",
                "https://img.example/1.jpg?name=default.jpg",
            )) {
            assertEquals(song, songArtworkAddress(icy(null, song)))
        }
    }

    /**
     * iHeart: what its fields say is no song has no song's picture, whatever address it gives, by
     * the rule its title is read by.
     */
    @Test
    fun iheartGivesAPictureForASongOnly() {
        val picture = "https://img.example/track/1?ops=fit(200,200)"

        assertEquals(picture, songArtworkAddress(icy(iheart("M", picture), "")))
        assertEquals(picture, songArtworkAddress(icy(iheart("F", picture), null)))
        assertEquals(picture, songArtworkAddress(link("URL", iheart("M", picture))))
        assertEquals(picture, songArtworkAddress(tag("One", iheart("F", picture))))
        assertNull(songArtworkAddress(icy(iheart("T", picture), null)))
        assertNull(songArtworkAddress(link("URL", iheart("T", picture))))
        val fields = "amgArtworkURL=\"$picture\" length=\"0\""
        val plain = "https://img.example/1.jpg"
        val resized = "http://img.example/imscale?w=195&img=http%3A//img.example/show.jpg&h=195"
        assertEquals(resized, songArtworkAddress(tag("One", iheart("M", resized))))
        for (other in
            listOf(
                icy(iheart("B", picture), null),
                icy(iheart("T", picture), "https://img.example/1.jpg"),
                icy(" - text=\"Promo\" song_spot=\"F\" $fields", null),
                icy("Station - text=\"Ident\" $fields", null),
                icy("title=\"Promo\",artist=\"null\",url=\"song_spot=\"F\" $fields\"", null),
                tag("One", iheart("B", picture)),
                tag(" ", iheart("F", picture)),
                tag("null", iheart("F", picture)),
                link("URL", iheart("F", picture)),
                // No picture by another route: an address in the query of the one it names, a link
                // beside the fields, or the fields in a text and the picture in a link.
                tag("One", iheart("T", resized)),
                tag(" ", iheart("F", resized)),
                tag("null", iheart("M", resized)),
                tag("One", iheart("T", ""), UrlLinkFrame("WXXX", "URL", plain)),
                tag("One", iheart("T", ""), UrlLinkFrame("WXXX", "artworkURL_640x", plain)),
                tag("One", plain, TextInformationFrame("TXXX", "URL", fieldsOf("T"))),
                tag("One", plain, TextInformationFrame("TXXX", "cue_type", ImmutableList.of("ad"))),
            )) {
            assertNull("$other", songArtworkAddress(other))
            assertEquals("$other", "", songText(other).orEmpty())
        }
        assertNull(songArtworkAddress(icy(iheart("M", "null"), null)))
        assertNull(songArtworkAddress(icy("song_spot=\"M\" amgArtworkURL=\"$picture", null)))
    }

    /**
     * A link that is not a picture's may name one in its query, or be only the fields of one: the
     * first such address in a field named for the song's picture counts, never the one it is in.
     */
    @Test
    fun anAddressInALinksFieldsIsThePicture() {
        val picture = "https://img.example/a b.jpg?x=1"
        val sent = "https%3A%2F%2Fimg.example%2Fa+b.jpg%3Fx%3D1"

        for (link in
            listOf(
                "http://metadata.example/?TITLE=One&ART=$sent&INFO=",
                "http://metadata.example/song?site=https%3A%2F%2Fa.example&art=$sent",
                "http://metadata.example/?cover=$sent&art=https%3A%2F%2Fimg.example%2F2.jpg",
                "http://metadata.example/?creative=https%3A%2F%2Fa.example%2F2.jpg&albumArtUrl=$sent",
                "WWW_ALBUM_ART=$sent",
                "&artist=One&title=Two&picture=$sent",
                "picture=$sent",
                "picture=$sent&title=Who Are You?",
            )) {
            assertEquals(link, picture, songArtworkAddress(icy("A - One", link)))
            assertEquals(link, picture, songArtworkAddress(link("URL", link)))
        }
        assertEquals(
            "https://img.example/1.jpg",
            songArtworkAddress(icy(null, "picture=https://img.example/1.jpg")),
        )
        for (link in
            listOf(
                "https://station.example/?utm_source=stream&next=https%3A%2F%2Fa.example%2F",
                "&artist=One&album=http%3A%2F%2Fwww.station.example",
                "&artist=One&title=Two&website=&picture=One%20-%20Two.jpg",
                "http://metadata.example/?ART=",
                "https://station.example/?utm_source=stream&og_image=$sent",
                "https://station.example/listen?logo=$sent",
                "https://station.example/go?redirect=$sent",
                "https://ads.example/click?id=1&creative=$sent&cb=123",
                "&artist=$sent&title=Two&buycd=$sent",
                "station_logo=$sent",
                "avatar=$sent",
                "http://metadata.example/?category=advert&ALBUM_ART=&commercial_information=$sent",
                "http://metadata.example/?ART=%zz&B=http%3A%2F%2F",
                "http://metadata.example/?ART=https%3A%2F%2Fstation.example%2Flogo.png",
            )) {
            assertNull(link, songArtworkAddress(icy("A - One", link)))
        }
    }

    /** Of several sizes, the widest that is not shrunk, or the narrowest if all would be. */
    @Test
    fun theSizeNearestTheOneKeptIsChosen() {
        assertEquals(sized(1200), songArtworkAddress(sizes(320, 1300, 1200, 480)))
        assertEquals(
            sized(MAX_LOGO_SIDE),
            songArtworkAddress(sizes(MAX_LOGO_SIDE + 1, MAX_LOGO_SIDE, 640)),
        )
        assertEquals(sized(1200), songArtworkAddress(sizes(3000, 1200, 2000)))
        assertEquals(
            sized(320),
            songArtworkAddress(
                Metadata(
                    UrlLinkFrame("WXXX", "artworkURL_640x", "https://ads.example/?id=1"),
                    UrlLinkFrame("WXXX", "artworkURL_320x320", sized(320)),
                    UrlLinkFrame("WXXX", "URL", "https://img.example/other.jpg"),
                ),
            ),
        )
    }

    /** JSON names a picture only for a song, and only where the group puts it. */
    @Test
    fun jsonThatIsNotASongsNamesNoPicture() {
        val picture = "https://img.example/1"
        val rds = """{"type":"song","cover":"$picture","id":1}"""
        val rtl =
            """{"songInfo":{"present":{"class":"Music","mus_sng_itunescoverbig":"$picture"}}}"""

        assertEquals(picture, songArtworkAddress(text("TXXX", "JSI3", rds)))
        assertEquals(picture, songArtworkAddress(text("TEXT", null, rtl)))
        assertNull(songArtworkAddress(text("TXXX", "TEXT", rtl)))
        assertNull(songArtworkAddress(text("TXXX", null, rds)))
        assertNull(songArtworkAddress(text("TIT2", null, rds)))
        for (other in
            listOf(
                "",
                "Oscar Brown Jr.",
                "null",
                "[]",
                "{}",
                rds.dropLast(1),
                rds.replace("song", "talk"),
                rds.replace("\"song\"", "{}"),
                rds.replace("\"$picture\"", "null"),
                rtl.replace("Music", "Commercial"),
                rtl.replace("present", "future"),
                """{"songInfo":null}""",
                """{"songInfo":{"present":null}}""",
                """{"songInfo":[]}""",
            )) {
            assertNull(other, songArtworkAddress(text("TXXX", "JSI3", other)))
            assertNull(other, songArtworkAddress(text("TEXT", null, other)))
        }
    }

    /**
     * docs/quality.md, untrusted data: a tag may be megabytes long and made to be slow to read. It
     * gives no address, at once.
     */
    @Test
    fun hugeAndHostileTextGivesNoAddressQuickly() {
        val length = 4 * 1024 * 1024
        songArtworkAddress(text("TXXX", "JSI3", "{}"))

        withinProcessorTime(1.0) {
            for (unit in
                listOf(
                    "a",
                    "\"",
                    "amgArtworkURL=\"",
                    "xamgArtworkURL=\"",
                    "[",
                    "{\"cover\":",
                    "https://img.example/logo",
                    "artworkURL_1x",
                )) {
                val huge = unit.repeat(length / unit.length)
                assertNull(unit, songArtworkAddress(icy(huge, huge)))
                assertNull(unit, songArtworkAddress(link("URL", huge)))
                assertNull(unit, songArtworkAddress(link(huge, huge)))
                assertNull(unit, songArtworkAddress(text("TEXT", null, huge)))
                assertNull(unit, songArtworkAddress(text("TXXX", "JSI3", huge)))
                // As long as is read at all, nested as deep as that allows.
                assertNull(unit, songArtworkAddress(text("TXXX", "JSI3", huge.take(8_000))))
            }
        }
    }

    /**
     * docs/quality.md, untrusted data: a tag may hold a million small frames, each made to fail. It
     * is read as fast as a short one, and only its first frames are: an address after them is not.
     */
    @Test
    fun aTagOfManySmallFramesIsReadQuickly() {
        val frames = 500_000
        songArtworkAddress(text("TXXX", "JSI3", "{}"))

        for (frame in
            listOf(
                UrlLinkFrame("WXXX", "URL", "x"),
                UrlLinkFrame("WXXX", "URL", "http://"),
                UrlLinkFrame("WXXX", "URL", "a=http://&".repeat(200)),
                UrlLinkFrame("WXXX", "artworkURL_1x", "http://a/b"),
                TextInformationFrame("TEXT", null, ImmutableList.of("{")),
                TextInformationFrame("TXXX", "JSI3", ImmutableList.of("{}}")),
            )) {
            val tag = Metadata(List(frames) { frame })
            withinProcessorTime(0.1) { assertNull(songArtworkAddress(tag)) }
        }
    }

    /** The first frames of a tag are enough for every real one, and no more are read. */
    @Test
    fun onlyTheFirstFramesOfATagAreRead() {
        val other = TextInformationFrame("TXXX", "cart", ImmutableList.of("524V"))
        val link = UrlLinkFrame("WXXX", "URL", "https://img.example/1.jpg")

        assertEquals(link.url, songArtworkAddress(Metadata(List(MAX_FRAMES - 1) { other } + link)))
        assertNull(songArtworkAddress(Metadata(List(MAX_FRAMES) { other } + link)))
    }

    /** A piece of metadata with nothing in it, or nothing about the song, has no address. */
    @Test
    fun metadataWithoutAnAddressGivesNone() {
        assertNull(songArtworkAddress(Metadata()))
        assertNull(songArtworkAddress(icy("Miles Davis - So What", null)))
        assertNull(songArtworkAddress(text("TIT2", null, "So What")))
    }

    private fun decoded(sample: String): Metadata {
        val icy = sample.endsWith(".icy")
        val type = if (icy) MimeTypes.APPLICATION_ICY else MimeTypes.APPLICATION_ID3
        val decoder =
            MetadataDecoders.createDecoder(Format.Builder().setSampleMimeType(type).build())
        val input =
            MetadataInputBuffer().apply { data = ByteBuffer.wrap(ArtworkSamples.bytes(sample)) }
        return checkNotNull(decoder.decode(input)) { "$sample does not decode" }
    }

    private fun icy(title: String?, url: String?) = Metadata(IcyInfo(ByteArray(0), title, url))

    private fun link(description: String?, url: String) =
        Metadata(UrlLinkFrame("WXXX", description, url))

    private fun text(id: String, description: String?, value: String) =
        Metadata(TextInformationFrame(id, description, ImmutableList.of(value)))

    /** An HLS tag with the title and [artist] of an item, and its fields as a link. */
    private fun tag(artist: String, fields: String, vararg others: Metadata.Entry) =
        Metadata(
            TextInformationFrame("TIT2", null, ImmutableList.of("Two")),
            TextInformationFrame("TPE1", null, ImmutableList.of(artist)),
            UrlLinkFrame("WXXX", "URL", fields),
            *others,
        )

    private fun fieldsOf(spot: String) = ImmutableList.of(iheart(spot, ""))

    private fun iheart(spot: String, picture: String) =
        "One - text=\"Two\" song_spot=\"$spot\" amgArtworkURL=\"$picture\" length=\"00:03:39\""

    private fun sizes(vararg widths: Int) =
        Metadata(widths.map { UrlLinkFrame("WXXX", "artworkURL_${it}x", sized(it)) })

    private fun sized(width: Int) = "https://img.example/1.jpg?w=$width"
}

/** The samples in `app/src/test/resources/stream-metadata/artwork`, by file name. */
internal object ArtworkSamples {
    private const val FOLDER = "/stream-metadata/artwork"

    fun names(): List<String> =
        checkNotNull(File(checkNotNull(javaClass.getResource(FOLDER)).toURI()).list()).sorted()

    fun bytes(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("$FOLDER/$name")) { "No sample $name" }
            .use { it.readBytes() }

    fun text(name: String): String = String(bytes(name))
}
