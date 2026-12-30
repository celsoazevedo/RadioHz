package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.metadata.MetadataDecoderFactory
import androidx.media3.extractor.metadata.MetadataDecoder
import androidx.media3.extractor.metadata.MetadataInputBuffer
import androidx.media3.extractor.metadata.SimpleMetadataDecoder
import androidx.media3.extractor.metadata.icy.IcyInfo
import com.google.common.base.Ascii
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/**
 * The decoders of the stream's timed metadata: Media3's own, except for ICY. Media3 reads an ICY
 * block with the pattern `(.+?)='(.*?)';`, which backtracks: a block of 4,080 bytes made for it
 * holds the player's thread for about 25 seconds, and a station may send one every few seconds.
 * [IcyBlockDecoder] reads the same in one pass.
 */
@OptIn(UnstableApi::class)
internal object MetadataDecoders : MetadataDecoderFactory {
    override fun supportsFormat(format: Format): Boolean =
        MetadataDecoderFactory.DEFAULT.supportsFormat(format)

    override fun createDecoder(format: Format): MetadataDecoder =
        if (format.sampleMimeType == MimeTypes.APPLICATION_ICY) IcyBlockDecoder()
        else MetadataDecoderFactory.DEFAULT.createDecoder(format)
}

/**
 * Reads an ICY block as Media3's `IcyDecoder` does, in time linear in its length: a run of
 * `key='value';` elements, each key at least one character, each value ending at the first `';`
 * after its `='`. `StreamTitle` and `StreamUrl`, in any case, give the title and the address. The
 * text is UTF-8, or else ISO-8859-1, as ICY names no encoding.
 */
@OptIn(UnstableApi::class)
private class IcyBlockDecoder : SimpleMetadataDecoder() {
    override fun decode(inputBuffer: MetadataInputBuffer, buffer: ByteBuffer): Metadata {
        val bytes = ByteArray(buffer.limit()).also { buffer.get(it) }
        val text = decodeOrNull(bytes, Charsets.UTF_8) ?: decodeOrNull(bytes, Charsets.ISO_8859_1)
        var title: String? = null
        var url: String? = null
        var start = 0
        while (text != null) {
            val equals = text.indexOf("='", start + 1)
            if (equals < 0) break
            val end = text.indexOf("';", equals + 2)
            if (end < 0) break
            val value = text.substring(equals + 2, end)
            when (Ascii.toLowerCase(text.substring(start, equals))) {
                "streamtitle" -> title = value
                "streamurl" -> url = value
            }
            start = end + 2
        }
        return Metadata(IcyInfo(bytes, title, url))
    }
}

/** [bytes] as text in [charset], or null when they are not valid in it. */
internal fun decodeOrNull(bytes: ByteArray, charset: Charset): String? =
    try {
        charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
