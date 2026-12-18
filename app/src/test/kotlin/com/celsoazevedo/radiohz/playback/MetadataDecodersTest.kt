package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.MetadataInputBuffer
import androidx.media3.extractor.metadata.icy.IcyDecoder
import androidx.media3.extractor.metadata.icy.IcyInfo
import java.nio.ByteBuffer
import kotlin.random.Random
import kotlin.time.measureTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decoders of the stream's timed metadata (docs/playback.md, song information). A station sends
 * an ICY block of up to 4,080 bytes as often as it likes, and the player's thread decodes each one,
 * so no block may take long to read.
 */
@OptIn(UnstableApi::class)
class MetadataDecodersTest {
    @Test
    fun theStreamTitleAndAddressAreRead() {
        val info = icy("StreamTitle='Miles Davis - So What';StreamUrl='https://a.example/';")

        assertEquals("Miles Davis - So What", info.title)
        assertEquals("https://a.example/", info.url)
    }

    @Test
    fun keysAreReadInAnyCaseAndOthersAreSkipped() {
        val info = icy("adw_ad='true';STREAMTITLE='It''s Late';durationMilliseconds='1000';")

        assertEquals("It''s Late", info.title)
    }

    @Test
    fun theRawBlockIsKept() {
        val bytes = "StreamTitle='A';".toByteArray()

        assertArrayEquals(bytes, decode(bytes).rawMetadata)
    }

    @Test
    fun textThatIsNotUtf8IsReadAsLatin1() {
        val bytes = "StreamTitle='Caf\u00e9';".toByteArray(Charsets.ISO_8859_1)

        assertEquals("Caf\u00e9", decode(bytes).title)
    }

    /** The largest ICY block, made to make a backtracking pattern slow, is read at once. */
    @Test
    fun aHostileBlockOfTheLargestSizeIsReadQuickly() {
        for (unit in listOf("a='", "='", "a=';", "'", "a='b';='")) {
            val text = unit.repeat(MAX_ICY_BYTES / unit.length).take(MAX_ICY_BYTES)
            val time = measureTime { icy(text) }
            assertTrue("$unit took $time", time.inWholeMilliseconds < 500)
        }
    }

    /**
     * Media3's own decoder is the reference for what a block means; on short blocks of the
     * characters that matter, with fixed seeds, both read the same title and address.
     */
    @Test
    fun blocksAreReadAsMedia3ReadsThem() {
        val alphabet = "ab='; StreamTitleUrl"
        for (seed in 1..3) {
            val random = Random(seed)
            repeat(5_000) {
                val text = buildString {
                    repeat(random.nextInt(0, 40)) {
                        append(
                            when (random.nextInt(6)) {
                                0 -> "StreamTitle='"
                                1 -> "StreamUrl='"
                                2 -> "';"
                                else -> alphabet[random.nextInt(alphabet.length)]
                            },
                        )
                    }
                }
                val expected = media3(text)
                val actual = icy(text)
                assertEquals(text, expected.title, actual.title)
                assertEquals(text, expected.url, actual.url)
            }
        }
    }

    @Test
    fun otherMetadataIsLeftToMedia3() {
        val id3 = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_ID3).build()
        val other = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()

        assertTrue(MetadataDecoders.supportsFormat(id3))
        assertTrue(!MetadataDecoders.supportsFormat(other))
    }

    private fun icy(text: String): IcyInfo = decode(text.toByteArray())

    private fun decode(bytes: ByteArray): IcyInfo {
        val decoder = MetadataDecoders.createDecoder(ICY)
        return decoder.decode(input(bytes))!!.get(0) as IcyInfo
    }

    private fun media3(text: String): IcyInfo {
        val metadata: Metadata = IcyDecoder().decode(input(text.toByteArray()))!!
        return metadata.get(0) as IcyInfo
    }

    private fun input(bytes: ByteArray) =
        MetadataInputBuffer().apply { data = ByteBuffer.wrap(bytes) }

    private companion object {
        val ICY: Format = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_ICY).build()

        /** The longest ICY block: its length byte counts 16 bytes, at most 255 times. */
        const val MAX_ICY_BYTES = 255 * 16
    }
}
